# SPDX-License-Identifier: EUPL-1.2
"""Exercise failure paths without a daemon."""
import os
import subprocess
import unittest
from unittest.mock import Mock, patch

import rehearse


class RehearsalTest(unittest.TestCase):
    def test_remote_endpoint_stops_before_contacting_the_engine(self):
        with patch.dict(os.environ, {"DOCKER_HOST": "ssh://example.invalid"}, clear=True), \
                patch.object(rehearse, "docker") as call:
            with self.assertRaises(SystemExit):
                rehearse.local_engine()
            call.assert_not_called()

    def test_remote_context_stops_after_local_context_inspection(self):
        with patch.dict(os.environ, {}, clear=True), \
                patch.object(rehearse, "docker", return_value="tcp://example.invalid") as call:
            with self.assertRaises(SystemExit):
                rehearse.local_engine()
            call.assert_called_once_with("context", "inspect", "--format", "{{.Endpoints.docker.Host}}")

    def test_unresponsive_daemon_does_not_leave_a_blocked_cli(self):
        proc = Mock()
        proc.poll.return_value = None
        with patch.object(rehearse, "docker", side_effect=subprocess.TimeoutExpired("docker", 5)):
            with self.assertRaises(subprocess.TimeoutExpired):
                rehearse.terminate(proc, "fixture")
        proc.kill.assert_called_once_with()
