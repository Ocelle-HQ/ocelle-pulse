# SPDX-License-Identifier: EUPL-1.2
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import unittest

from observe import select

HERE = Path(__file__).resolve().parent
VALID = {"session_id": "11111111-2222-4333-8444-555555555555", "hook_event_name": "SessionStart"}


class ProjectionTest(unittest.TestCase):
    def test_reject_ambiguous_or_unverified_identity(self):
        for change in ({"agent_id": None}, {"parent_session_id": "child"}, {"session_id": "private-marker"},
                       {"hook_event_name": "Unknown"}, {"session_id": None}):
            self.assertIsNone(select(VALID | change))

    def test_hook_to_verified_replay_and_receiver_offline(self):
        command = [sys.executable, "-IB", str(HERE / "observe.py")]
        config = json.loads(subprocess.check_output(command + ["--settings"]))
        fixture = HERE.parents[1] / "contracts/fixtures/gemini/turn.tsv"
        with tempfile.TemporaryDirectory() as tmp, socket.socket(socket.AF_UNIX) as server:
            path = os.path.join(tmp, "host")
            server.bind(path)
            server.listen()
            server.settimeout(1)
            for record in fixture.read_text().splitlines():
                event = record.split("\t")[0]
                self.assertIn(event, config["hooks"])
                payload = VALID | {"hook_event_name": event, "prompt": "private-marker"}
                self.invoke(command, path, payload)
                peer, _ = server.accept()
                with peer:
                    self.assertEqual((record + "\n").encode(), peer.makefile("rb").read())
        self.invoke(command, path, VALID)

    def invoke(self, command, path, payload):
        result = subprocess.run(command, input=json.dumps(payload).encode(), timeout=3, check=True,
                                env={"PULSE_HOOK_SOCKET": path}, capture_output=True)
        self.assertEqual((b"", b""), (result.stdout, result.stderr))
