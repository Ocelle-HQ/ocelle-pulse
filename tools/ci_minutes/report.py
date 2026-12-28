# SPDX-License-Identifier: EUPL-1.2
"""Measure selected Pulse PR runs using read-only GitHub Actions metadata."""
import argparse
import base64
import json
import re
import subprocess
from datetime import datetime
from time import monotonic

REPO = "Ocelle-HQ/ocelle-pulse"
TARGET_SECONDS = {"draft": (300, 600), "ready": (720, 1800)}
MAX_ATTEMPTS = 5


def github_reader():
    deadline = monotonic() + 45

    def get(path):
        remaining = deadline - monotonic()
        if remaining <= 0:
            return None
        try:
            raw = subprocess.check_output(
                ["gh", "api", "--hostname", "github.com", "--method", "GET",
                 f"repos/{REPO}/{path}"], timeout=min(remaining, 10),
                stderr=subprocess.DEVNULL)
            return json.loads(raw)
        except (OSError, subprocess.SubprocessError, ValueError):
            return None

    return get


def inventory(response):
    """Recognize Pulse's simple jobs block. Unknown layouts cannot prove coverage."""
    try:
        text = base64.b64decode(response["content"]).decode()
    except (TypeError, KeyError, ValueError):
        return set()
    jobs = set()
    reading = False
    for line in text.splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if not reading:
            reading = line == "jobs:"
        elif line.startswith("    "):
            if re.match(r"    (name|strategy|uses):", line):
                return set()
        else:
            match = re.fullmatch(r"  ([a-zA-Z_][\w-]*):", line)
            if not match or match[1] in jobs:
                return set()
            jobs.add(match[1])
    return jobs


def window(intervals):
    if not intervals:
        return dict(start=None, end=None, elapsed_seconds=0, runner_seconds=0, runner_minutes=0)
    first = min(start for start, _ in intervals)
    last = max(end for _, end in intervals)
    seconds = sum((end - start).total_seconds() for start, end in intervals)
    return dict(start=first, end=last, elapsed_seconds=(last - first).total_seconds(),
                runner_seconds=seconds, runner_minutes=round(seconds / 60, 3))


def check_stage(stage, job):
    conclusion = job.get("conclusion")
    if conclusion in (None, "cancelled"):
        return False
    if job.get("name") == "verify":
        steps = [s.get("conclusion") for s in (job.get("steps") or [])
                 if isinstance(s, dict) and s.get("name") == "Require Sonar configuration for promotion"]
        if len(steps) != 1 or steps[0] not in ("skipped", "success", "failure"):
            return False
        # A previous failure can skip promotion even when the PR is ready.
        if steps[0] == "skipped" and conclusion != "success":
            return False
        draft = steps[0] == "skipped"
    elif job.get("name") == "codeql":
        draft = conclusion == "skipped"
    else:
        return False
    if draft != (stage == "draft"):
        raise ValueError("Selected stage conflicts with verify or codeql evidence")
    return True


def measure(stage, run, number, page, expected, seen, intervals):
    jobs = page.get("jobs") or []
    issues = []
    if not jobs or len(jobs) != page.get("total_count"):
        issues.append("missing or truncated job list")
    names = set()
    spans = []
    skipped = cancelled = 0
    confirmed = False
    for job in jobs:
        if (job.get("run_id"), job.get("run_attempt"), job.get("head_sha")) != (
                run["id"], number, run["head_sha"]):
            raise ValueError("Job does not belong to selected attempt")
        if not job.get("id") or job["id"] in seen:
            issues.append("missing or duplicate job ID")
            continue
        seen.add(job["id"])
        name = job.get("name")
        if name in names:
            issues.append("duplicate job name")
        names.add(name)
        if job.get("status") != "completed" or not job.get("conclusion"):
            issues.append("unfinished job")
            continue
        if check_stage(stage, job):
            confirmed = True
        if job["conclusion"] == "skipped":
            skipped += 1
            continue
        if job["conclusion"] == "cancelled":
            cancelled += 1
        try:
            start, end = (datetime.strptime(job[key], "%Y-%m-%dT%H:%M:%SZ")
                          for key in ("started_at", "completed_at"))
            if end < start:
                raise ValueError
            spans.append((start, end))
        except (TypeError, ValueError, KeyError):
            issues.append("missing or invalid duration")
    # GitHub can retry only failed jobs, so subsequent attempts can be subsets.
    if not expected or not names <= expected or (number == 1 and names != expected):
        issues.append("missing or unknown jobs")
    intervals.extend(spans)
    return dict(run=run["id"], attempt=number, skipped=skipped, cancelled=cancelled,
                issues=issues, **window(spans)), confirmed


def report(stage, ci, security, get):
    issues, attempts, intervals = [], [], []
    seen = set()
    identity = None
    created = set()
    for workflow, run_id in (("ci", ci), ("security", security)):
        run = get(f"actions/runs/{run_id}") if run_id else None
        if not run:
            issues.append(f"{workflow} run unavailable")
            continue
        path = f".github/workflows/{workflow}.yml"
        if (run.get("id") != run_id or run.get("path") != path
                or run.get("repository", {}).get("full_name") != REPO
                or run.get("event") != "pull_request"):
            raise ValueError("Expected Pulse CI and Security PR runs in that order")
        prs = run.get("pull_requests") or []
        sha = run.get("head_sha", "")
        if (not isinstance(prs, list) or len(prs) != 1 or not isinstance(prs[0], dict)
                or not prs[0].get("number") or not isinstance(sha, str)
                or not re.fullmatch("[0-9a-f]{40}", sha)):
            issues.append(f"{workflow} PR or revision unknown")
            continue
        pair = (prs[0]["number"], sha)
        if identity and identity != pair:
            raise ValueError("Different PRs or revisions")
        identity = pair
        created.add(run.get("created_at"))
        if run.get("status") != "completed":
            issues.append(f"{workflow} run unfinished")
        expected = inventory(get(f"contents/{path}?ref={sha}"))
        count = run.get("run_attempt")
        if type(count) is not int:
            count = 0
        if not 1 <= count <= MAX_ATTEMPTS:
            issues.append(f"{workflow} attempt count missing or above limit")
        confirmed = False
        for number in range(1, min(count, MAX_ATTEMPTS) + 1):
            page = get(f"actions/runs/{run_id}/attempts/{number}/jobs?per_page=100")
            row, evidence = measure(stage, run, number, page or {}, expected, seen, intervals)
            attempts.append(row)
            confirmed |= evidence
        if not confirmed:
            issues.append(f"{workflow} stage unconfirmed")
    if len(created) > 1 or None in created:
        issues.append("could not match PR event timestamps")
    totals = window(intervals)
    elapsed, runner = TARGET_SECONDS[stage]
    comparison = "within"
    if issues or any(row["issues"] for row in attempts) or not intervals:
        comparison = "incomplete"
    elif totals["elapsed_seconds"] > elapsed or totals["runner_seconds"] > runner:
        comparison = "over"
    pr, sha = identity or (None, None)
    return dict(pr=pr, revision=sha, stage=stage, comparison=comparison, issues=issues,
                target_elapsed_seconds=elapsed, target_runner_seconds=runner,
                attempts=attempts, **totals)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage", choices=TARGET_SECONDS)
    parser.add_argument("ci", type=int, help="Pulse CI run ID")
    parser.add_argument("security", type=int, nargs="?", help="Security run ID")
    args = parser.parse_args()
    try:
        result = report(args.stage, args.ci, args.security, github_reader())
    except ValueError as error:
        parser.error(str(error))
    print(json.dumps(result, indent=2, default=lambda t: t.isoformat() + "Z"))
    return int(result["comparison"] == "incomplete")


if __name__ == "__main__":
    raise SystemExit(main())
