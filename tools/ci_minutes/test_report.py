# SPDX-License-Identifier: EUPL-1.2
"""Public Actions metadata fixtures. No network or checkout required."""
import base64
import unittest

from report import report


def workflow(*names):
    source = "jobs:\n" + "".join(f"  {n}:\n    runs-on: ubuntu-latest\n" for n in names)
    return {"content": base64.b64encode(source.encode()).decode()}


def job(run, name, conclusion="success", attempt=1, **fields):
    return dict(id=run * 100 + attempt, name=name, run_id=run, run_attempt=attempt,
                head_sha="a" * 40, status="completed", conclusion=conclusion,
                started_at="2026-01-01T10:00:00Z", completed_at="2026-01-01T10:05:00Z",
                steps=[{"name": "Require Sonar configuration for promotion",
                        "conclusion": "success"}]) | fields


class TimingTests(unittest.TestCase):
    def setUp(self):
        self.api = {}
        for run, file, name in [
            (1, "ci", "verify"),
            (2, "security", "codeql"),
        ]:
            path = f".github/workflows/{file}.yml"
            self.api[f"contents/{path}?ref={'a' * 40}"] = workflow(name)
            self.api[f"actions/runs/{run}"] = dict(
                id=run, head_sha="a" * 40, run_attempt=1, event="pull_request",
                path=path, created_at="2026-01-01T09:59:55Z", status="completed",
                repository={"full_name": "Ocelle-HQ/ocelle-pulse"}, pull_requests=[{"number": 7}])
            self.api[f"actions/runs/{run}/attempts/1/jobs?per_page=100"] = dict(
                total_count=1, jobs=[job(run, name)])
        self.verify = self.api["actions/runs/1/attempts/1/jobs?per_page=100"]["jobs"][0]
        self.security = self.api["actions/runs/2/attempts/1/jobs?per_page=100"]
        self.codeql = self.security["jobs"][0]

    def read(self, stage="ready", security=2):
        return report(stage, 1, security, self.api.get)

    def test_parallel(self):
        result = self.read()
        self.assertEqual((300, 600, "within"), (
            result["elapsed_seconds"], result["runner_seconds"], result["comparison"]))

    def test_old_draft_skips_do_not_run_backwards(self):
        self.api[f"contents/.github/workflows/security.yml?ref={'a' * 40}"] = workflow("codeql", "dependencies")
        self.verify["steps"][0]["conclusion"] = "skipped"
        self.codeql.update(conclusion="skipped", completed_at="2026-01-01T09:59:59Z")
        self.assertEqual("incomplete", self.read("draft")["comparison"])
        self.security.update(total_count=2, jobs=[self.codeql, job(2, "dependencies", "skipped", id=21)])
        result = self.read("draft")
        self.assertEqual("within", result["comparison"])
        self.assertEqual(300, result["runner_seconds"])
        self.assertEqual(2, result["attempts"][1]["skipped"])

    def test_retry_includes_cancelled_time_and_idle_gap(self):
        self.api["actions/runs/1"]["run_attempt"] = 2
        self.verify.update(conclusion="cancelled", steps=[])
        retry = job(1, "verify", attempt=2, started_at="2026-01-01T10:10:00Z",
                    completed_at="2026-01-01T10:12:01Z")
        self.api["actions/runs/1/attempts/2/jobs?per_page=100"] = dict(total_count=1, jobs=[retry])
        result = self.read()
        self.assertEqual(1, result["attempts"][0]["cancelled"])
        self.assertEqual((721, 721, "over"), (
            result["elapsed_seconds"], result["runner_seconds"], result["comparison"]))

    def test_missing_retry_preserves_previous_totals(self):
        self.api["actions/runs/1"]["run_attempt"] = 2
        result = self.read()
        self.assertEqual("incomplete", result["comparison"])
        self.assertEqual(600, result["runner_seconds"])

    def test_missing_workflow(self):
        self.assertEqual("incomplete", self.read(security=None)["comparison"])

    def test_mixed_stages_even_on_same_sha(self):
        self.verify["steps"][0]["conclusion"] = "skipped"
        for stage in ("draft", "ready"):
            with self.assertRaises(ValueError):
                self.read(stage)

    def test_bad_intervals(self):
        for end in (None, "bad", "2026-01-01T09:59:59Z"):
            self.codeql.update(conclusion="cancelled", completed_at=end)
            result = self.read()
            self.assertEqual("incomplete", result["comparison"])
            self.assertEqual(300, result["runner_seconds"])

    def test_missing_job_and_duplicate(self):
        self.security.update(total_count=2)
        self.assertEqual("incomplete", self.read()["comparison"])
        self.security["jobs"].append(self.codeql)
        result = self.read()
        self.assertEqual("incomplete", result["comparison"])
        self.assertEqual(600, result["runner_seconds"])

    def test_reject_unrelated_run(self):
        for changes in (dict(head_sha="b" * 40), dict(pull_requests=[{"number": 8}]),
                        dict(path=".github/workflows/ci.yml"), dict(event="push")):
            with self.subTest(changes=changes):
                self.setUp()
                self.api["actions/runs/2"].update(changes)
                with self.assertRaises(ValueError):
                    self.read()

    def test_unknown_inventory(self):
        self.api[f"contents/.github/workflows/security.yml?ref={'a' * 40}"] = {"content": "bad"}
        self.assertEqual("incomplete", self.read()["comparison"])

    def test_minutes_and_target_boundary(self):
        self.codeql.update(completed_at="2026-01-01T10:12:00Z")
        result = self.read()
        self.assertEqual("within", result["comparison"])
        self.assertEqual(17, result["runner_minutes"])
        self.codeql.update(completed_at="2026-01-01T10:12:01Z")
        self.assertEqual("over", self.read()["comparison"])

    def test_bounded_attempts(self):
        self.api["actions/runs/1"]["run_attempt"] = 1000000
        result = self.read()
        self.assertEqual("incomplete", result["comparison"])
        self.assertEqual(6, len(result["attempts"]))

    def test_event_and_stage_ambiguity(self):
        self.api["actions/runs/2"]["created_at"] = "2026-01-01T11:00:00Z"
        self.assertEqual("incomplete", self.read()["comparison"])
        self.api["actions/runs/2"]["created_at"] = "2026-01-01T09:59:55Z"
        self.verify.update(steps=[])
        self.assertEqual("incomplete", self.read()["comparison"])

    def test_unavailable_job_and_wrong_attempt(self):
        self.codeql.update(status="queued")
        self.assertEqual("incomplete", self.read()["comparison"])
        self.codeql.update(run_attempt=2)
        with self.assertRaises(ValueError):
            self.read()

    def test_unsupported_workflow_shape(self):
        source = b"jobs:\n  codeql:\n    strategy:\n      matrix: {}\n"
        self.api[f"contents/.github/workflows/security.yml?ref={'a' * 40}"] = {
            "content": base64.b64encode(source).decode()}
        self.assertEqual("incomplete", self.read()["comparison"])

    def test_incomplete_metadata_preserves_other_workflow(self):
        for target, key, value in (
            ("job", "name", None), ("job", "steps", None),
            ("run", "head_sha", None), ("run", "run_attempt", "bad"),
        ):
            with self.subTest(key=key):
                self.setUp()
                data = self.verify if target == "job" else self.api["actions/runs/1"]
                if key == "name":
                    del data[key]
                else:
                    data[key] = value
                result = self.read()
                self.assertEqual("incomplete", result["comparison"])
                self.assertGreaterEqual(result["runner_seconds"], 300)
