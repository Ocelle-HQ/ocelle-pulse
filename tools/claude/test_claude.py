# SPDX-License-Identifier: EUPL-1.2
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import unittest

from claude_hook import select
from hook_runner import handle

HERE = Path(__file__).resolve().parent
PARENT = "11111111-2222-4333-8444-555555555555"
CHILD = "a0123456789bcdef0"
MARKER = "SYNTHETIC_PRIVATE_MARKER"


class ClaudeTests(unittest.TestCase):
    def invoke(self, data, path=None):
        env = {} if path is None else {"PULSE_HOOK_SOCKET": path}
        result = subprocess.run([sys.executable, "-IB", str(HERE / "claude_hook.py")],
                                env=env, input=data, capture_output=True, timeout=3, check=True)
        self.assertEqual((b"", b""), (result.stdout, result.stderr))

    def test_synthetic_replay_delivers_only_fixture_to_host(self):
        fixture = HERE.parents[1] / "contracts/fixtures/claude/lifecycle.tsv"
        with tempfile.TemporaryDirectory() as tmp, socket.socket(socket.AF_UNIX) as listener:
            path = os.path.join(tmp, "host")
            listener.bind(path)
            listener.listen()
            listener.settimeout(1)
            for line in fixture.read_text().splitlines():
                event, _ = line.split("\t")
                data = {"hook_event_name": event, "session_id": PARENT,
                        "prompt": MARKER, "transcript_path": MARKER, "tool_input": {"arg": MARKER}}
                if event.startswith("Subagent"):
                    data["agent_id"] = CHILD
                self.invoke(json.dumps(data).encode(), path)
                peer, _ = listener.accept()
                with peer:
                    self.assertEqual(line.encode() + b"\n", peer.makefile("rb").read())
        self.assertNotEqual(handle("claude", PARENT), handle("codex", PARENT))
        self.assertNotEqual(handle("claude", PARENT, CHILD), handle("claude", "other", CHILD))

    def test_ambiguous_events_are_ignored(self):
        valid = {"hook_event_name": "Stop", "session_id": PARENT}
        for change in ({"agent_id": CHILD}, {"agent_id": None}, {"session_id": MARKER},
                       {"session_id": None}, {"hook_event_name": "SubagentStart"},
                       {"hook_event_name": "SubagentStop", "agent_id": "/path"},
                       {"hook_event_name": "PreToolUse"}, {"hook_event_name": "PermissionRequest"}):
            self.assertIsNone(select(valid | change))

    def test_invalid_input_and_absent_listener_are_silent(self):
        valid = json.dumps({"hook_event_name": "SessionStart", "session_id": PARENT}).encode()
        self.invoke(valid)
        with tempfile.TemporaryDirectory() as tmp, socket.socket(socket.AF_UNIX) as listener:
            path = os.path.join(tmp, "host")
            self.invoke(valid, path)
            listener.bind(path)
            listener.listen()
            listener.setblocking(False)
            for payload in (b"{", b"[]", b"\xff", valid + b" " * 65536,
                            b'{"session_id":"bad",' + valid[1:]):
                self.invoke(payload, path)
            with self.assertRaises(BlockingIOError):
                listener.accept()
