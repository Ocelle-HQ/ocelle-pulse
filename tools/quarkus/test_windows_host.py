# SPDX-License-Identifier: EUPL-1.2
"""Offline failure controls. These cannot establish a native Windows pass."""
from contextlib import redirect_stdout
import io
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, call, patch

import windows_host as host


class WindowsHostTest(unittest.TestCase):
    def test_require_exact_pid_and_only_one_loopback_listener(self):
        row = " TCP  127.0.0.1:8080  0.0.0.0:0   LISTENING   41\n"
        other = row.replace("41", "414")
        host.check_listener(other + row, 41, 8080)
        for table in ("", other, row + row, row.replace("8080", "8081"),
                      row.replace("127.0.0.1", "0.0.0.0"), row + row.replace("127.0.0.1", "[::]")):
            with self.subTest(table=table), self.assertRaises(SystemExit):
                host.check_listener(table, 41, 8080)

    def test_probe_only_cannot_pass(self):
        proc = Mock()
        proc.poll.return_value = None
        log = Mock()
        log.read_bytes.return_value = b"Pulse ready: 0\nProfile prod activated."
        with self.assertRaises(SystemExit):
            host.ready(proc, log, Mock())

    @patch.object(host, "listener")
    @patch.object(host, "request")
    @patch.object(host, "snapshot")
    def test_rotation_checks_both_grants_while_reader_is_open(self, snapshot, request, listener):
        proc = Mock()
        proc.poll.return_value = None
        held = io.BytesIO(b"old")
        with patch.object(host, "shared_reader", side_effect=[held, io.BytesIO(b"x" * 43)]):
            snapshot.side_effect = lambda *_: self.assertFalse(held.closed)
            grant = host.rotate(proc, 123, Mock(), "old")
        self.assertTrue(held.closed)
        self.assertEqual(grant, "x" * 43)
        listener.assert_called_once_with(proc, 123)
        request.assert_called_once_with(123, host.PATH, 401, "old")
        snapshot.assert_called_once_with(123, grant)

    def test_unchanged_grant_cannot_pass(self):
        proc = Mock()
        proc.poll.return_value = None
        with patch.object(host, "shared_reader", return_value=io.BytesIO(b"old")), \
                patch.object(host, "read_grant", return_value="old"), \
                patch.object(host.time, "sleep"), patch.object(host.time, "monotonic", side_effect=[0, 1, 91]), \
                self.assertRaises(SystemExit):
            host.rotate(proc, 123, Mock(), "old")

    @patch.object(host, "snapshot")
    def test_producer_sends_two_complete_frames_and_requires_busy(self, snapshot):
        proc = Mock()
        busy = {"sessions": [{"activity": "busy"}], "revision": 2}
        snapshot.side_effect = [{"sessions": []}, busy]
        self.assertEqual(host.produce(proc, 123, "test"), busy)
        self.assertEqual(proc.stdin.write.call_args_list, [
            call((event + "\t" + host.HANDLE + "\n").encode()) for event in ("SessionStart", "UserPromptSubmit")])
        proc.stdin.close.assert_called_once()
        snapshot.side_effect = [{"sessions": []}, {"sessions": [{"activity": "idle"}], "revision": 1}]
        with patch.object(host.time, "sleep"), patch.object(host.time, "monotonic", side_effect=[0, 1, 11]), \
                self.assertRaises(RuntimeError):
            host.produce(proc, 123, "test")

    @patch.object(host, "request")
    @patch.object(host, "check_routes")
    def test_restart_rejects_stale_credentials_and_cannot_pass_on_empty_database(self, routes, request):
        before = {"revision": 2, "cursor": "previous", "sessions": [{"activity": "busy"}]}
        routes.return_value = before
        host.recover(123, "new", "old", before)
        self.assertEqual(request.call_args_list, [
            call(123, host.PATH, 401, "old"),
            call(123, host.PATH + "/events", 409, "new", headers=[("Last-Event-ID", "previous")])])
        for change in ({"revision": 1}, {"sessions": []}, {"sessions": [{"activity": "idle"}]}):
            routes.return_value = before | change
            with self.assertRaises(SystemExit):
                host.recover(123, "new", "old", before)

    def test_nonzero_exit_or_leftover_directory_fails_shutdown(self):
        proc = Mock()
        proc.poll.return_value = None
        log = Mock()
        log.read_bytes.return_value = b"Pulse stopped"
        with TemporaryDirectory() as work:
            for status in (0, 1):
                proc.wait.return_value = status
                marker = Path(work) / "keep.running"
                marker.touch()
                with self.assertRaises(SystemExit):
                    host.stop(proc, Path(work), log, ["test"])
                self.assertFalse(marker.exists())

    def test_failed_launch_kills_child_and_withholds_details(self):
        proc = Mock()
        proc.poll.return_value = None
        with patch.object(host, "start", return_value=proc), patch.object(host, "ready", side_effect=OSError("private")), \
                patch.object(host.sys, "argv", ["test", "."]), redirect_stdout(io.StringIO()) as output:
            self.assertEqual(host.main(), 1)
        proc.kill.assert_called_once()
        self.assertEqual(output.getvalue(), "FAIL memory-start\n")


if __name__ == "__main__":
    unittest.main()
