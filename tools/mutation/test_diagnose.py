# SPDX-License-Identifier: EUPL-1.2
import sys
import unittest
from time import monotonic
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

import diagnose as d


class EvidenceTests(unittest.TestCase):
    def test_find_the_current_decision_by_expression(self):
        text = d.SESSIONS.read_text()
        line = d.decision_line(text)
        self.assertIn("now.compareTo(reading.deadline()) >= 0", text.splitlines()[line - 1])
        self.assertEqual(line + 2, d.decision_line("\n\n" + text))
        for drift in (text.replace(">= 0", "> 0"), text + text):
            with self.assertRaises(d.Missing):
                d.decision_line(drift)

    def test_only_equality_checks_removed_from_isolated_copy(self):
        original = d.TEST.read_text()
        reference = d.isolate(original)
        self.assertEqual(1, reference.count("@Test"))
        self.assertNotIn("@Property", reference)
        self.assertIn("void expiryIsExclusive()", reference)
        control = d.weaken(reference)
        self.assertEqual(3, len(reference.splitlines()) - len(control.splitlines()))
        self.assertIn("LIMIT.minusNanos(1)", control)
        self.assertEqual(d.TEST.read_text(), original)
        with self.assertRaises(d.Missing):
            d.weaken(control)
        with self.assertRaises(d.Missing):
            d.isolate(original.replace("expiryIsExclusive", "renamed"))

    def test_exact_mutant_and_killer(self):
        row = ("Sessions.java,dev.ocelle.pulse.domain.Sessions,"
               "org.pitest.mutationtest.engine.gregor.mutators.ConditionalsBoundaryMutator,"
               "consensus,69,")
        killed = (row + "KILLED,dev.ocelle.pulse.domain.SessionTest.[engine:junit-jupiter]/"
                  "[class:dev.ocelle.pulse.domain.SessionTest]/[method:expiryIsExclusive()]\n")
        survived = row + "SURVIVED,none\n"
        self.assertEqual("KILLED", d.outcome(killed, 69))
        self.assertEqual("SURVIVED", d.outcome(survived, 69))
        for invalid in ("", "nonsense", killed + killed, killed.replace("69", "70"),
                        killed.replace("expiryIsExclusive", "other"),
                        killed.replace("consensus", "observe"),
                        killed.replace("KILLED", "TIMED_OUT"), survived.replace("SURVIVED", "NO_COVERAGE")):
            with self.subTest(invalid=invalid), self.assertRaises(d.Missing):
                d.outcome(invalid, 69)

    def test_refuse_unverified_artifact(self):
        with self.assertRaises(d.Missing):
            d.verify(b"changed", "0" * 64)

    def test_shared_time_limit(self):
        with self.assertRaises(d.Missing):
            d.command(monotonic() - 1, "unreachable")
        with self.assertRaises(d.Missing):
            d.command(monotonic() + 0.1, sys.executable, "-c", "import time; time.sleep(20)")

    def test_dirty_and_untracked_inputs_override_skip(self):
        for tracked, new, expected in (("", "", False), ("Sessions.java", "", True),
                                       ("", "SessionTest.java", True)):
            run = Mock(side_effect=["a" * 40, tracked, new])
            self.assertEqual(expected, d.changed("HEAD", run))
            self.assertIn("diff", run.call_args_list[1].args)
            self.assertNotIn("--cached", run.call_args_list[1].args)
            self.assertIn("--others", run.call_args_list[2].args)

    def test_skip_before_preparation(self):
        with patch.object(sys, "argv", ["diagnose.py", "--base", "HEAD"]), \
                patch.object(d, "changed", return_value=False), \
                patch.object(d, "diagnose") as trial, redirect_stdout(StringIO()) as output:
            self.assertEqual(0, d.main())
            self.assertIn("SKIPPED", output.getvalue())
            trial.assert_not_called()

    def test_unavailable_engine_is_missing_evidence(self):
        with patch.object(sys, "argv", ["diagnose.py"]), \
                patch.object(d, "diagnose", side_effect=d.Missing("java exited 1")), \
                redirect_stdout(StringIO()) as output:
            self.assertEqual(1, d.main())
            self.assertIn("MISSING EVIDENCE", output.getvalue())
            self.assertNotIn("detected", output.getvalue())

    def test_reference_survivor_or_killed_control_cannot_pass(self):
        for pair in (("SURVIVED", "SURVIVED"), ("KILLED", "KILLED"), ("KILLED", "SURVIVED")):
            run = Mock(side_effect=["openjdk 25.0.5", "javac 25.0.5", ""])
            with self.subTest(pair=pair), TemporaryDirectory() as work, \
                    patch.object(d, "classpath", return_value=""), \
                    patch.object(d, "trial", side_effect=pair), redirect_stdout(StringIO()), \
                    self.assertRaises(d.Missing):
                d.diagnose(Path(work), run)
