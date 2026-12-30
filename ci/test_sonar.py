"""Offline regression suite for the promotion check (ci/sonar.py).

Fixtures are ``.payload`` files under ``ci/fixtures`` — never tracked ``*.json``,
because ci/validate.py JSON-parses every tracked ``*.json``. No test touches the
network: the decision functions receive parsed payloads and an injected clock,
and the CLI tests mock the I/O shell. Every FR-005 refusal path has a test, plus
the US1 AS5 passing path with the identifier-only logging assertion (T009).
"""
import io
import json
import os
import shutil
import subprocess
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

import sonar

FIXTURES = Path(__file__).resolve().parent / 'fixtures'
# Injected clock: ce-task-ok was analysed 2026-12-28T20:21:37+0000 (P6 capture
# window), so NOW is fresh; ce-task-stale is 2026-12-20.
NOW = datetime(2026, 12, 28, 20, 25, 0, tzinfo=timezone.utc)
EXPECTED_KEY = 'Ocelle-HQ_ocelle-pulse'
CHECKOUT_SHA = '4444444444444444444444444444444444444444'
TOKEN_CANARY = 'sqt-canary-token-never-logged'
SAFE_LOG_LINE = r'^[A-Za-z0-9 .,_:=+/%()-]+$'


def payload(name):
    return json.loads((FIXTURES / name).read_text())


def report_fields(name):
    return sonar.parse_report_task((FIXTURES / name).read_text())


def push_context(**overrides):
    event = json.loads(json.dumps(payload('event-push.payload')))
    event.update(overrides)
    return {'checkout_sha': CHECKOUT_SHA, 'event': event, 'workspace_head': CHECKOUT_SHA}


def pr_context(head_sha=None, **overrides):
    event = json.loads(json.dumps(payload('event-pr.payload')))
    if head_sha is not None:
        event['pull_request']['head']['sha'] = head_sha
    event.update(overrides)
    return {'checkout_sha': CHECKOUT_SHA, 'event': event,
            'workspace_head': CHECKOUT_SHA, 'head_is_ancestor': True}


def bind(task='report-task-ok.payload', ce='ce-task-ok.payload', mode='push',
         context=None, expected=EXPECTED_KEY, now=NOW):
    return sonar.binding_reasons(None if task is None else report_fields(task),
                                 None if ce is None else payload(ce),
                                 expected, mode,
                                 context if context is not None else push_context(),
                                 now)


class BindingRefusals(unittest.TestCase):
    """FR-005: missing / incomplete / stale / mismatched evidence (US1 AS1-AS2)."""

    def test_missing_report_task(self):
        self.assertEqual(bind(task=None, ce=None), ['binding: report-task.txt missing'])

    def test_foreign_report_dashboard_project(self):
        reasons = bind(task='report-task-foreign-dashboard.payload')
        self.assertTrue(any('dashboard names' in r for r in reasons), reasons)
        self.assertTrue(any('projectKey' in r and 'does not match' in r for r in reasons),
                        reasons)

    def test_component_key_mismatch(self):
        reasons = bind(ce='ce-task-wrong-component.payload')
        self.assertTrue(any('componentKey' in r and 'does not match the expected project'
                            in r for r in reasons), reasons)

    def test_incomplete_ce_task(self):
        reasons = bind(ce='ce-task-no-analysis-id.payload')
        self.assertIn('binding: ce/task has no analysisId', reasons)

    def test_failed_compute_task(self):
        reasons = bind(ce='ce-task-failed-status.payload')
        self.assertIn('binding: ce/task status FAILED is not SUCCESS', reasons)

    def test_stale_report(self):
        reasons = bind(ce='ce-task-stale.payload')
        self.assertTrue(any('stale' in r for r in reasons), reasons)

    def test_checkout_identity_mismatch(self):
        context = {'checkout_sha': '9' * 40, 'event': payload('event-push.payload'),
                   'workspace_head': '9' * 40}
        reasons = bind(context=context)
        self.assertIn('binding: checkout identity does not match the push head SHA',
                      reasons)

    def test_pr_merge_ref_head_ancestor_passes(self):
        # actions/checkout checks out the merge ref: head != checkout, head is
        # an ancestor — the binding must accept this (hosted defect, run 52400562506).
        self.assertEqual(bind(mode='pr', context=pr_context(head_sha='7' * 40)), [])

    def test_pr_head_not_ancestor_refuses(self):
        context = pr_context(head_sha='7' * 40)
        context['head_is_ancestor'] = False
        reasons = bind(mode='pr', context=context)
        self.assertIn('binding: PR head SHA is not an ancestor of the checked-out '
                      'revision', reasons)

    def test_pr_head_ancestry_unverifiable_refuses(self):
        context = pr_context(head_sha='7' * 40)
        context['head_is_ancestor'] = None
        reasons = bind(mode='pr', context=context)
        self.assertIn('binding: PR head ancestry could not be verified', reasons)

    def test_stale_workspace_refuses(self):
        context = push_context()
        context['workspace_head'] = '9' * 40
        reasons = bind(context=context)
        self.assertIn('binding: workspace HEAD does not match GITHUB_SHA', reasons)

    def test_stale_workspace_refuses_pr_mode(self):
        context = pr_context(head_sha='7' * 40)
        context['workspace_head'] = '9' * 40
        reasons = bind(mode='pr', context=context)
        self.assertIn('binding: workspace HEAD does not match GITHUB_SHA', reasons)

    def test_workspace_head_unavailable_refuses(self):
        context = push_context()
        context['workspace_head'] = None
        reasons = bind(context=context)
        self.assertIn('binding: workspace HEAD unavailable', reasons)

    def test_push_range_unavailable_fails_closed(self):
        reasons = bind(context=push_context(before=None))
        self.assertIn('binding: push commit range unavailable', reasons)

    def test_pr_mode_requires_pr_context(self):
        reasons = bind(mode='pr', context={'checkout_sha': CHECKOUT_SHA, 'event': {}})
        self.assertIn('binding: PR event context missing', reasons)

    def test_bound_evidence_has_no_reasons(self):
        self.assertEqual(bind(mode='pr', context=pr_context()), [])


class ConditionRefusals(unittest.TestCase):
    """FR-005/FR-008: always-present set + fudge-aware omission (US1 AS3-AS4)."""

    def reasons(self, fixture, new_lines):
        return sonar.condition_reasons(payload(fixture)['projectStatus'], new_lines)[0]

    def test_always_present_condition_missing_fails_even_below_boundary(self):
        reasons = self.reasons('project-status-always-missing-condition.payload', 5)
        self.assertIn('condition: always-present condition '
                      'new_security_hotspots_reviewed is missing', reasons)

    def test_omission_below_boundary_tolerated_and_recorded(self):
        reasons, notes = sonar.condition_reasons(
            payload('project-status-omitted-fudged-metrics.payload')['projectStatus'], 19)
        self.assertEqual(reasons, [])
        self.assertEqual(len(notes), 2)
        self.assertTrue(all('fudge boundary' in n for n in notes), notes)

    def test_omission_at_boundary_fails(self):
        reasons = self.reasons('project-status-omitted-fudged-metrics.payload', 20)
        self.assertTrue(any('new_coverage omitted at 20 new lines' in r for r in reasons),
                        reasons)
        self.assertTrue(any('new_duplicated_lines_density omitted at 20 new lines' in r
                            for r in reasons), reasons)

    def test_omission_without_count_fails_closed(self):
        reasons = self.reasons('project-status-omitted-fudged-metrics.payload', None)
        self.assertTrue(any('new-lines count is unavailable' in r for r in reasons), reasons)

    def test_rating_regression_fails_despite_zero_violations(self):
        reasons = self.reasons('project-status-rating-regression.payload', 25)
        self.assertTrue(any('new_maintainability_rating status ERROR is not OK' in r
                            for r in reasons), reasons)
        self.assertNotIn(sonar.LEGACY_VIOLATIONS_REASON, reasons)

    def test_nonzero_new_violations_keeps_legacy_reason(self):
        reasons = self.reasons('project-status-violations-nonzero.payload', 25)
        self.assertIn(sonar.LEGACY_VIOLATIONS_REASON, reasons)

    def test_complete_gate_shape_has_no_reasons(self):
        reasons, notes = sonar.condition_reasons(
            payload('project-status-ok.payload')['projectStatus'], 25)
        self.assertEqual(reasons, [])
        self.assertEqual(notes, [])


class DebtRefusals(unittest.TestCase):
    """FR-002/FR-007: zero new issues of all severities; accepted debt independent."""

    def test_new_open_issues_present(self):
        reasons = sonar.debt_reasons(1, 0)
        self.assertIn('debt: 1 new open issues of any severity on new code', reasons)

    def test_accepted_debt_present(self):
        reasons = sonar.debt_reasons(0, 2)
        self.assertTrue(any('accepted issues on new code' in r for r in reasons), reasons)

    def test_unusable_totals_fail_closed(self):
        self.assertEqual(sonar.debt_reasons(None, None),
                         ['debt: open-issue total unavailable',
                          'debt: accepted-debt total unavailable'])

    def test_clean_debt(self):
        self.assertEqual(sonar.debt_reasons(0, 0), [])


class PureHelpers(unittest.TestCase):
    def test_safe_rejects_non_identifiers(self):
        self.assertEqual(sonar.safe('Bearer sqt-secret'), '?')
        self.assertEqual(sonar.safe('{"token": "x"}'), '?')
        self.assertEqual(sonar.safe('Ocelle-HQ_ocelle-pulse'), 'Ocelle-HQ_ocelle-pulse')
        self.assertEqual(sonar.safe('98.3'), '98.3')

    def test_timestamp_formats(self):
        self.assertIsNotNone(sonar.parse_timestamp('2026-12-28T20:21:37+0000'))
        self.assertIsNotNone(sonar.parse_timestamp('2026-12-28T20:21:37Z'))
        self.assertIsNone(sonar.parse_timestamp('not-a-time'))

    def test_count_new_lines_missing_range(self):
        count, reason = sonar.count_new_lines(None, CHECKOUT_SHA)
        self.assertIsNone(count)
        self.assertEqual(reason, 'commit range unavailable')


class FudgeCounter(unittest.TestCase):
    """DM-6: the fudge counter counts added Java-source lines in the analyzed
    source sets only; a large non-Java diff does not move the boundary."""

    def build_repo(self, java_lines=0, docs_lines=0):
        root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, root, True)

        def git(*args):
            return subprocess.run(['git', '-c', 'user.name=ci', '-c', 'user.email=noreply',
                                   *args], cwd=root, capture_output=True, text=True,
                                  check=True).stdout.strip()

        (root / 'pulse-domain/src/main/java').mkdir(parents=True)
        (root / 'pulse-local/src/testFixtures/java').mkdir(parents=True)
        (root / 'docs').mkdir()
        (root / 'sonar-project.properties').write_text(
            'sonar.projectKey=' + EXPECTED_KEY + '\n'
            'sonar.sources=pulse-domain/src/main/java\n'
            'sonar.tests=pulse-local/src/testFixtures/java\n')
        git('init', '-q')
        (root / 'pulse-domain/src/main/java/Base.java').write_text('class Base {}\n')
        (root / 'docs/base.md').write_text('base\n')
        git('add', '-A')
        git('commit', '-qm', 'base')
        base = git('rev-parse', 'HEAD')
        if java_lines:
            with (root / 'pulse-domain/src/main/java/Base.java').open('a') as handle:
                handle.writelines('// line %d\n' % n for n in range(java_lines))
        if docs_lines:
            (root / 'docs/huge.md').write_text('\n'.join('line' for _ in range(docs_lines)))
        git('add', '-A')
        git('commit', '-qm', 'head')
        # count_new_lines runs git in the process cwd, as production does.
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(root)
        return base, git('rev-parse', 'HEAD'), root

    def test_counts_only_java_lines_in_analyzed_roots(self):
        # 52404377039 shape: the Java counter stays tiny while docs/fixtures
        # contribute thousands of diff lines; a stray non-Java file under a
        # Java root and a testFixtures-root Java file both behave per DM-6.
        base, head, root = self.build_repo(docs_lines=3000)
        (root / 'pulse-local/src/testFixtures/java/Helper.java').write_text(
            '// fix\nHelper.java content\n')
        (root / 'pulse-domain/src/main/java/notes.txt').write_text('x\n')
        subprocess.run(['git', 'add', '-A'], cwd=root, check=True)
        subprocess.run(['git', '-c', 'user.name=ci', '-c', 'user.email=noreply',
                        'commit', '-qm', 'mixed'], cwd=root, check=True)
        head = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=root,
                              capture_output=True, text=True, check=True).stdout.strip()
        count, reason = sonar.count_new_lines(base, head)
        self.assertEqual((count, reason), (2, None))  # testFixtures Java only

    def test_boundary_sides_on_java_lines(self):
        for java_lines in (19, 20):
            with self.subTest(java_lines=java_lines):
                base, head, _ = self.build_repo(java_lines=java_lines, docs_lines=3000)
                self.assertEqual(sonar.count_new_lines(base, head), (java_lines, None))

    def test_unavailable_source_roots_fail_closed(self):
        root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, root, True)
        subprocess.run(['git', 'init', '-q'], cwd=root, check=True)
        (root / 'a.txt').write_text('a\n')
        subprocess.run(['git', 'add', '-A'], cwd=root, check=True)
        subprocess.run(['git', '-c', 'user.name=ci', '-c', 'user.email=noreply',
                        'commit', '-qm', 'base'], cwd=root, check=True)
        base = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=root,
                              capture_output=True, text=True, check=True).stdout.strip()
        (root / 'a.txt').write_text('a\nb\n')
        subprocess.run(['git', 'add', '-A'], cwd=root, check=True)
        subprocess.run(['git', '-c', 'user.name=ci', '-c', 'user.email=noreply',
                        'commit', '-qm', 'head'], cwd=root, check=True)
        head = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=root,
                              capture_output=True, text=True, check=True).stdout.strip()
        original_cwd = os.getcwd()
        os.chdir(root)
        self.addCleanup(os.chdir, original_cwd)
        count, reason = sonar.count_new_lines(base, head)
        self.assertEqual((count, reason), (None, 'analyzed source sets unavailable'))


class CliWiring(unittest.TestCase):
    """End-to-end decision through main(): real predicates, mocked I/O shell."""

    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        root = Path(workspace.name)
        (root / '.scannerwork').mkdir()
        (root / 'sonar-project.properties').write_text(
            'sonar.projectKey=' + EXPECTED_KEY + '\n')
        (root / '.scannerwork' / 'report-task.txt').write_text(
            (FIXTURES / 'report-task-ok.payload').read_text())
        original_cwd = os.getcwd()
        os.chdir(root)
        self.addCleanup(os.chdir, original_cwd)

    def run_cli(self, event_file, event_name, sha, api, count,
                workspace_head=None, head_is_ancestor=True):
        environment = {'SONAR_TOKEN': TOKEN_CANARY, 'GITHUB_EVENT_NAME': event_name,
                       'GITHUB_EVENT_PATH': str(event_file), 'GITHUB_SHA': sha}
        out, err = io.StringIO(), io.StringIO()
        with mock.patch.dict(os.environ, environment, clear=True), \
                mock.patch.object(sonar, 'read', side_effect=api), \
                mock.patch.object(sonar, 'count_new_lines', return_value=count), \
                mock.patch.object(sonar, 'workspace_head',
                                  return_value=CHECKOUT_SHA if workspace_head is None
                                  else workspace_head), \
                mock.patch.object(sonar, 'head_is_ancestor', return_value=head_is_ancestor):
            with redirect_stdout(out), redirect_stderr(err):
                code = sonar.main(now=NOW)
        return code, out.getvalue(), err.getvalue()

    @staticmethod
    def passing_api(endpoint, **params):
        if endpoint == 'ce/task':
            return payload('ce-task-ok.payload')
        if endpoint == 'qualitygates/project_status':
            return payload('project-status-ok.payload')
        if endpoint == 'issues/search':
            accepted = params.get('issueStatuses') == 'ACCEPTED'
            return payload('issues-accepted-zero.payload' if accepted
                           else 'issues-open-zero.payload')
        raise AssertionError('unexpected endpoint ' + endpoint)

    def test_pr_passing_path_logs_identifiers_only(self):
        code, out, err = self.run_cli(FIXTURES / 'event-pr.payload', 'pull_request',
                                      CHECKOUT_SHA, self.passing_api, (5, None))
        self.assertEqual(code, 0, err)
        self.assertIn('Sonar gate passed with zero new issues', out)
        self.assertIn('componentKey=' + EXPECTED_KEY, out)
        self.assertIn('analysisId=8c319bc3-d517-4407-8a96-9f87e8460c0f', out)
        for line in out.splitlines():
            self.assertRegex(line, SAFE_LOG_LINE)
        self.assertNotIn(TOKEN_CANARY, out)
        self.assertNotIn(TOKEN_CANARY, err)
        self.assertNotIn('Bearer', out)

    def test_push_mode_passes_without_pr_context(self):
        code, out, err = self.run_cli(FIXTURES / 'event-push.payload', 'push',
                                      CHECKOUT_SHA, self.passing_api, (3, None))
        self.assertEqual(code, 0, err)
        self.assertIn('mode=push', out)

    def test_missing_report_task_short_circuits(self):
        (Path('.scannerwork') / 'report-task.txt').unlink()
        code, out, err = self.run_cli(FIXTURES / 'event-push.payload', 'push',
                                      CHECKOUT_SHA, self.passing_api, (3, None))
        self.assertEqual(code, 1)
        self.assertIn('binding: report-task.txt missing', err)

    def test_binding_mismatch_records_reason_and_exits_nonzero(self):
        def api(endpoint, **params):
            if endpoint == 'ce/task':
                return payload('ce-task-wrong-component.payload')
            return self.passing_api(endpoint, **params)

        code, out, err = self.run_cli(FIXTURES / 'event-pr.payload', 'pull_request',
                                      CHECKOUT_SHA, api, (5, None))
        self.assertEqual(code, 1)
        self.assertIn('does not match the expected project', err)
        self.assertNotIn('Sonar gate passed', out)

    def test_stale_workspace_cli_refuses(self):
        code, out, err = self.run_cli(FIXTURES / 'event-push.payload', 'push',
                                      CHECKOUT_SHA, self.passing_api, (3, None),
                                      workspace_head='9' * 40)
        self.assertEqual(code, 1)
        self.assertIn('binding: workspace HEAD does not match GITHUB_SHA', err)
        self.assertNotIn('Sonar gate passed', out)

    def test_omitted_metrics_below_java_boundary_pass(self):
        # 52404377039 shape end to end: large non-Java diff, Java counter 2,
        # Sonar omits coverage/duplication by design — legitimate, recorded.
        def api(endpoint, **params):
            if endpoint == 'qualitygates/project_status':
                return payload('project-status-omitted-fudged-metrics.payload')
            return self.passing_api(endpoint, **params)

        code, out, err = self.run_cli(FIXTURES / 'event-push.payload', 'push',
                                      CHECKOUT_SHA, api, (2, None))
        self.assertEqual(code, 0, err)
        self.assertIn('note: new_coverage omitted below', out)

    def test_unavailable_push_range_fails_closed(self):
        code, out, err = self.run_cli(FIXTURES / 'event-push.payload', 'push',
                                      CHECKOUT_SHA, self.passing_api,
                                      (None, 'commit range unavailable'))
        self.assertEqual(code, 1)
        self.assertIn('fudge: commit range unavailable', err)


if __name__ == '__main__':
    unittest.main()