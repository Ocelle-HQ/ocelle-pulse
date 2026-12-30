"""Fail-closed promotion check for the SonarQube Cloud analysis of this job.

Binding is by construction (research.md P5/P6): the same-job
``.scannerwork/report-task.txt`` names the compute task; ``ce/task`` — keyed by
that task id, never by a ``project_analyses`` key (those 404, P6) — must be
SUCCESS with the expected componentKey and a fresh timestamp; the checkout
identity must match the GitHub event. ``ce/task`` carries no revision field, so
the revision binding is the fresh same-job construction plus checkout identity:
the workspace HEAD must equal GITHUB_SHA (stale-workspace check), and in PR mode
— where actions/checkout checks out the merge ref, so GITHUB_SHA is the merge
commit, never the PR head — the event's head SHA must be an ancestor of the
checked-out revision (fetch-depth: 0 history). PR-event analyses were verified
by the hosted controls (WP05); the PR binding code path is kept and fails
closed on any missing PR context.

Two modes (plan IC-02): ``pr`` (pull_request events, PR context demanded) and
non-PR (push and everything else — no PR-context demand; the fudge-aware
omission rule counts the push range ``event.before..event.after``). The fudge
boundary counts DIFF new lines (``git diff --numstat``), never Sonar's
new-lines-to-cover counter (carried item 7), restricted per operator DM-6 to
added Java-source lines in the analyzed source sets (``sonar-project.properties``
``sonar.sources``/``sonar.tests`` roots) — non-Java diff lines do not count.

The decision functions below are pure and offline (fixtures in ``ci/fixtures``,
suite in ``ci/test_sonar.py``); network, git and environment I/O lives in the
``main`` shell. The token rides ``add_unredirected_header`` (the
``sonar_failure.py`` pattern) and logs carry safe identifiers only (NFR-002).
"""
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urlparse
from urllib.request import Request, urlopen

REPORT_TASK_FILE = '.scannerwork/report-task.txt'
PROJECT_KEY_FILE = 'sonar-project.properties'
SONAR_BASE_URL = 'https://sonarcloud.io'
# The scanner blocks on the gate (sonar.qualitygate.wait=true, 240 s), so a
# just-recorded analysis is minutes old; the window only needs job headroom.
FRESHNESS_WINDOW_SECONDS = 1800
FUTURE_SKEW_SECONDS = 60
# Quality-gate fudge factor: duplication ignored until new lines >= 20,
# coverage until new lines to cover >= 20 (research.md P4). The check counts
# diff new lines for BOTH (conservative proxy, carried item 7).
FUDGE_BOUNDARY_LINES = 20
ALWAYS_PRESENT_CONDITIONS = (
    'new_reliability_rating',
    'new_security_rating',
    'new_maintainability_rating',
    'new_security_hotspots_reviewed',
    'new_violations',
)
FUDGE_ELIGIBLE_CONDITIONS = ('new_coverage', 'new_duplicated_lines_density')
# Verbatim refusal reason of the pre-hardening check, kept for continuity.
LEGACY_VIOLATIONS_REASON = ('Missing or nonzero new issues. Require Number of '
                            'issues on new code = 0.')


def read(endpoint, **params):
    """One authenticated Web API call; the token never rides a redirect."""
    url = SONAR_BASE_URL + '/api/' + endpoint + '?' + urlencode(params)
    request = Request(url)
    request.add_unredirected_header('Authorization', 'Bearer ' + os.environ['SONAR_TOKEN'])
    with urlopen(request, timeout=30) as response:
        return json.load(response)


def safe(value):
    """Whitelist log values to bare identifiers; anything else becomes '?'."""
    text = str(value)
    return text if re.fullmatch(r'[A-Za-z0-9_.-]+(?::[A-Za-z0-9_.-]+)?', text) else '?'


def parse_timestamp(text):
    """Parse Sonar timestamps (``…+0000``, ``…Z``, ISO) to aware UTC datetimes."""
    text = text.strip()
    if text.endswith('Z'):
        text = text[:-1] + '+00:00'
    text = re.sub(r'([+-]\d{2})(\d{2})$', r'\1:\2', text)
    try:
        parsed = datetime.fromisoformat(text)
    except ValueError:
        return None
    if parsed.tzinfo is None:
        return parsed.replace(tzinfo=timezone.utc)
    return parsed


def parse_report_task(text):
    return dict(line.split('=', 1) for line in text.splitlines() if '=' in line)


def expected_component_key():
    """The project key this checkout must bind to, from sonar-project.properties."""
    try:
        properties = Path(PROJECT_KEY_FILE).read_text()
    except OSError:
        return None
    match = re.search(r'^sonar\.projectKey=(\S+)\s*$', properties, re.M)
    return match.group(1) if match else None


def workspace_head():
    """SHA of the workspace's checked-out revision (None when git cannot answer)."""
    try:
        result = subprocess.run(['git', 'rev-parse', 'HEAD'],
                                capture_output=True, text=True, timeout=30, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return None
    if result.returncode != 0:
        return None
    sha = result.stdout.strip()
    return sha if re.fullmatch(r'[0-9a-fA-F]{7,40}', sha) else None


def head_is_ancestor(ancestor, descendant):
    """True when ``ancestor`` is an ancestor of ``descendant``; None when git
    cannot answer (missing SHAs, unknown revisions, git failure) — callers fail
    closed on None."""
    if not ancestor or not descendant:
        return None
    try:
        result = subprocess.run(['git', 'merge-base', '--is-ancestor', ancestor, descendant],
                                capture_output=True, text=True, timeout=30, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return None
    if result.returncode == 0:
        return True
    if result.returncode == 1:
        return False
    return None


def analyzed_source_roots():
    """Source roots declared in sonar-project.properties (``sonar.sources`` +
    ``sonar.tests``), the analyzed source sets the DM-6 counter is restricted to."""
    try:
        properties = Path(PROJECT_KEY_FILE).read_text()
    except OSError:
        return None
    roots = []
    for line in properties.splitlines():
        key, separator, value = line.partition('=')
        if separator and key.strip() in ('sonar.sources', 'sonar.tests'):
            roots.extend(part.strip() for part in value.split(',') if part.strip())
    return roots or None


def numstat_path(raw):
    """Path column of a numstat row, resolving rename forms to the new path."""
    path = raw.strip().strip('"')
    if '{' in path and '=>' in path:
        prefix, rest = path.split('{', 1)
        old_new, suffix = rest.split('}', 1)
        return prefix + old_new.split('=>', 1)[1].strip() + suffix
    if '=>' in path:
        return path.split('=>', 1)[1].strip()
    return path


def count_new_lines(base, head):
    """Added Java-source lines in ``base..head`` per ``git diff --numstat``
    (the DM-6 fudge counter).

    Restricted to ``.java`` files under the analyzed source roots; non-Java
    paths (docs, specs, Python, fixtures, build files) do not count. Returns
    ``(count, reason)``; ``count`` is None when the range or the source sets
    cannot be measured (missing SHAs, unknown revisions, git failure).
    Binary-file rows (``-``) contribute nothing, which keeps the count
    conservative.
    """
    if not base or not head:
        return None, 'commit range unavailable'
    roots = analyzed_source_roots()
    if not roots:
        return None, 'analyzed source sets unavailable'
    try:
        result = subprocess.run(['git', 'diff', '--numstat', base, head],
                                capture_output=True, text=True, timeout=60, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return None, 'commit range unavailable (git diff did not run)'
    if result.returncode != 0:
        return None, ('commit range unavailable (git diff rejected '
                      + safe(base[:12]) + '..' + safe(head[:12]) + ')')
    added = 0
    for line in result.stdout.splitlines():
        fields = line.split('\t')
        if len(fields) < 3 or not fields[0].isdigit():
            continue
        path = numstat_path(fields[2])
        if path.endswith('.java') and any(path.startswith(root + '/') for root in roots):
            added += int(fields[0])
    return added, None


def binding_reasons(task_fields, ce_task, expected_component_key_value, mode, context, now):
    """Pure binding evaluation: report-task + ce/task + event/checkout identity.

    ``task_fields`` is the parsed report-task.txt (None when the file is absent);
    ``ce_task`` the parsed ce/task payload; ``context`` carries ``checkout_sha``
    and the parsed GitHub ``event``; ``now`` is an injected aware UTC datetime so
    freshness is deterministic under test. Returns refusal reasons (empty = bound).
    """
    if task_fields is None:
        return ['binding: report-task.txt missing']
    reasons = []
    if not expected_component_key_value:
        reasons.append('binding: sonar-project.properties has no sonar.projectKey')
    if not task_fields.get('ceTaskId'):
        reasons.append('binding: report-task.txt has no ceTaskId')
    dashboard_key = parse_qs(urlparse(task_fields.get('dashboardUrl', '')).query).get('id', [''])[0]
    if not dashboard_key:
        reasons.append('binding: report-task.txt dashboardUrl has no project id')
    elif expected_component_key_value and dashboard_key != expected_component_key_value:
        reasons.append('binding: report-task.txt dashboard names ' + safe(dashboard_key)
                       + ', not the expected project')
    if task_fields.get('serverUrl') != SONAR_BASE_URL:
        reasons.append('binding: report-task.txt serverUrl is not SonarQube Cloud')
    report_key = task_fields.get('projectKey')
    if report_key and expected_component_key_value and report_key != expected_component_key_value:
        reasons.append('binding: report-task.txt projectKey ' + safe(report_key)
                       + ' does not match the expected project')

    task = (ce_task or {}).get('task') or {}
    if not task:
        reasons.append('binding: ce/task returned no task record')
        return reasons
    status = task.get('status')
    if status is None:
        reasons.append('binding: ce/task has no status')
    elif status != 'SUCCESS':
        reasons.append('binding: ce/task status ' + safe(status) + ' is not SUCCESS')
    component = task.get('componentKey')
    if component is None:
        reasons.append('binding: ce/task has no componentKey')
    elif expected_component_key_value and component != expected_component_key_value:
        reasons.append('binding: ce/task componentKey ' + safe(component)
                       + ' does not match the expected project')
    if not task.get('analysisId'):
        reasons.append('binding: ce/task has no analysisId')
    stamp_text = task.get('analysedAt') or task.get('submittedAt')
    if not stamp_text:
        reasons.append('binding: ce/task has no analysis timestamp')
    else:
        stamp = parse_timestamp(stamp_text)
        if stamp is None:
            reasons.append('binding: ce/task timestamp is unparseable')
        else:
            age = (now - stamp).total_seconds()
            if age > FRESHNESS_WINDOW_SECONDS:
                reasons.append('binding: analysis is stale (' + str(int(age))
                               + ' s old, window ' + str(FRESHNESS_WINDOW_SECONDS) + ' s)')
            elif age < -FUTURE_SKEW_SECONDS:
                reasons.append('binding: ce/task timestamp is in the future')

    checkout = context.get('checkout_sha')
    if not checkout:
        reasons.append('binding: GITHUB_SHA missing')
    workspace = context.get('workspace_head')
    if not workspace:
        reasons.append('binding: workspace HEAD unavailable')
    elif checkout and workspace != checkout:
        reasons.append('binding: workspace HEAD does not match GITHUB_SHA')
    event = context.get('event')
    if mode == 'pr':
        pull = event.get('pull_request') if isinstance(event, dict) else None
        if not isinstance(pull, dict):
            reasons.append('binding: PR event context missing')
        else:
            head = (pull.get('head') or {}).get('sha')
            if not head:
                reasons.append('binding: PR head SHA missing')
            else:
                # The checkout is the merge ref (refs/pull/N/merge): head !=
                # checkout is normal; head must be an ancestor of it instead.
                ancestry = context.get('head_is_ancestor')
                if ancestry is None:
                    reasons.append('binding: PR head ancestry could not be verified')
                elif not ancestry:
                    reasons.append('binding: PR head SHA is not an ancestor of the '
                                   'checked-out revision')
            number = pull.get('number')
            if not isinstance(number, int) or number < 1:
                reasons.append('binding: PR number missing')
    else:
        before = event.get('before') if isinstance(event, dict) else None
        after = event.get('after') if isinstance(event, dict) else None
        if not before or not after:
            reasons.append('binding: push commit range unavailable')
        elif checkout and after != checkout:
            reasons.append('binding: checkout identity does not match the push head SHA')
    return reasons


def condition_reasons(project_status, new_lines):
    """Pure condition evaluation. Returns ``(reasons, notes)``.

    The always-present set is enforced independently of the overall gate status;
    coverage/duplication omission is tolerated only below the fudge boundary
    counted from DIFF new lines (``new_lines``; None = count unavailable).
    """
    reasons = []
    notes = []
    status = project_status.get('status')
    if status is None:
        reasons.append('condition: quality gate payload has no status')
    elif status != 'OK':
        reasons.append('condition: quality gate status ' + safe(status) + ' is not OK')
    conditions = {c.get('metricKey'): c for c in project_status.get('conditions', [])
                  if isinstance(c, dict)}
    for key in ALWAYS_PRESENT_CONDITIONS:
        condition = conditions.get(key)
        if condition is None:
            reasons.append('condition: always-present condition ' + key + ' is missing')
            continue
        condition_status = condition.get('status')
        if condition_status is None:
            reasons.append('condition: ' + key + ' has no status')
        elif condition_status != 'OK':
            reasons.append('condition: ' + key + ' status ' + safe(condition_status)
                           + ' is not OK')
        if key == 'new_violations' and condition.get('actualValue') != '0':
            reasons.append(LEGACY_VIOLATIONS_REASON)
    for key in FUDGE_ELIGIBLE_CONDITIONS:
        condition = conditions.get(key)
        if condition is None:
            if new_lines is None:
                reasons.append('condition: ' + key + ' omitted and the new-lines count is unavailable')
            elif new_lines >= FUDGE_BOUNDARY_LINES:
                reasons.append('condition: ' + key + ' omitted at ' + str(new_lines)
                               + ' new lines (fudge boundary ' + str(FUDGE_BOUNDARY_LINES) + ')')
            else:
                notes.append('note: ' + key + ' omitted below the '
                             + str(FUDGE_BOUNDARY_LINES) + '-new-line fudge boundary ('
                             + str(new_lines) + ' new lines)')
            continue
        condition_status = condition.get('status')
        if condition_status is None:
            reasons.append('condition: ' + key + ' has no status')
        elif condition_status != 'OK':
            reasons.append('condition: ' + key + ' status ' + safe(condition_status)
                           + ' is not OK')
        if condition.get('actualValue') in (None, ''):
            reasons.append('condition: ' + key + ' has no actualValue')
    return reasons, notes


def debt_reasons(open_total, accepted_total):
    """Zero new open issues of ALL severities and zero new accepted debt.

    Accepted debt is not a gate condition (research.md P4) and is enforced
    independently here; totals are ``None`` when the query result is unusable.
    """
    reasons = []
    if open_total is None:
        reasons.append('debt: open-issue total unavailable')
    elif open_total != 0:
        reasons.append('debt: ' + str(open_total) + ' new open issues of any severity on new code')
    if accepted_total is None:
        reasons.append('debt: accepted-debt total unavailable')
    elif accepted_total != 0:
        reasons.append('debt: ' + str(accepted_total)
                       + ' accepted issues on new code (accepted debt is never a gate condition)')
    return reasons


def issue_total(payload):
    paging = payload.get('paging') or {}
    total = paging.get('total', payload.get('total'))
    return total if isinstance(total, int) else None


def _fail(reasons):
    for reason in reasons:
        print(reason, file=sys.stderr, flush=True)
    return 1


def _log_pass(mode, task_fields, ce_task, gate, new_lines, notes):
    task = ce_task.get('task', {})
    print('promotion-check: mode=' + safe(mode)
          + ' componentKey=' + safe(task.get('componentKey'))
          + ' analysisId=' + safe(task.get('analysisId'))
          + ' ceTaskId=' + safe(task_fields.get('ceTaskId'))
          + ' newLines=' + safe(new_lines), flush=True)
    for condition in gate.get('conditions', []):
        print('condition ' + safe(condition.get('metricKey'))
              + ' status=' + safe(condition.get('status'))
              + ' actual=' + safe(condition.get('actualValue'))
              + ' threshold=' + safe(condition.get('errorThreshold')), flush=True)
    for note in notes:
        print(note, flush=True)
    print('Sonar gate passed with zero new issues', flush=True)


def main(now=None):
    """Run the check; ``now`` is injectable for deterministic freshness tests."""
    if not os.environ.get('SONAR_TOKEN'):
        return _fail(['binding: SONAR_TOKEN missing'])
    event_name = os.environ.get('GITHUB_EVENT_NAME', '')
    checkout_sha = os.environ.get('GITHUB_SHA', '')
    event = None
    event_path = os.environ.get('GITHUB_EVENT_PATH', '')
    if event_path:
        try:
            event = json.loads(Path(event_path).read_text())
        except (OSError, ValueError):
            event = None
    if not isinstance(event, dict):
        return _fail(['binding: GitHub event context unavailable'])
    mode = 'pr' if event_name.startswith('pull_request') else 'push'

    report_path = Path(REPORT_TASK_FILE)
    task_fields = parse_report_task(report_path.read_text()) if report_path.is_file() else None
    if task_fields is None:
        return _fail(['binding: report-task.txt missing'])
    try:
        ce_task = read('ce/task', id=task_fields['ceTaskId'])
    except KeyError:
        return _fail(['binding: report-task.txt has no ceTaskId'])
    except (HTTPError, URLError):
        return _fail(['binding: Sonar API call failed (ce/task)'])

    expected_key = expected_component_key()
    context = {'checkout_sha': checkout_sha, 'event': event,
               'workspace_head': workspace_head()}
    if mode == 'pr':
        context['head_is_ancestor'] = head_is_ancestor(
            ((event.get('pull_request') or {}).get('head') or {}).get('sha'), checkout_sha)
    reasons = binding_reasons(task_fields, ce_task, expected_key, mode, context,
                              now if now is not None else datetime.now(timezone.utc))
    if reasons:
        return _fail(reasons)

    if mode == 'pr':
        pull = event.get('pull_request') or {}
        base = (pull.get('base') or {}).get('sha')
        head = (pull.get('head') or {}).get('sha')
    else:
        base, head = event.get('before'), event.get('after')
    new_lines, range_reason = count_new_lines(base, head)
    if new_lines is None:
        reasons.append('fudge: ' + range_reason)

    analysis_id = ce_task['task']['analysisId']
    issue_params = {'componentKeys': expected_key, 'sinceLeakPeriod': 'true'}
    if mode == 'pr':
        issue_params['pullRequest'] = event['pull_request']['number']
    try:
        gate = read('qualitygates/project_status', analysisId=analysis_id)
        open_total = issue_total(read('issues/search', issueStatuses='OPEN', **issue_params))
        accepted_total = issue_total(read('issues/search', issueStatuses='ACCEPTED',
                                          **issue_params))
    except (HTTPError, URLError):
        return _fail(['binding: Sonar API call failed (conditions/issues)'])
    gate = gate.get('projectStatus') if isinstance(gate, dict) else None
    if not isinstance(gate, dict):
        return _fail(['condition: quality gate payload has no projectStatus'])

    condition_failures, notes = condition_reasons(gate, new_lines)
    reasons.extend(condition_failures)
    reasons.extend(debt_reasons(open_total, accepted_total))
    if reasons:
        return _fail(reasons)
    _log_pass(mode, task_fields, ce_task, gate, new_lines, notes)
    return 0


if __name__ == '__main__':
    sys.exit(main())