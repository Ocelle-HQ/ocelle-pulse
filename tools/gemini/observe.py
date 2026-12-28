# SPDX-License-Identifier: EUPL-1.2
"""Opt-in Gemini CLI projection. Never forward the original hook payload."""
from pathlib import Path
import sys
import re
import shlex
import json

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "claude"))
from hook_runner import run

EVENTS = ('SessionStart', 'BeforeAgent', 'AfterAgent', 'SessionEnd')


def select(payload):
    event = payload.get("hook_event_name")
    session = payload.get("session_id")
    if not isinstance(session, str) or not re.fullmatch(r"[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}", session):
        return None
    if event not in EVENTS or any(k in payload for k in ("agent_id", "parent_session_id", "parent_agent_id")):
        return None
    return event, session


if __name__ == "__main__":
    if sys.argv[1:] == ["--settings"]:
        cmd = shlex.join([sys.executable, "-IB", str(Path(__file__).resolve())])
        hook = {"type": "command", "command": cmd, "timeout": 2000}
        print(json.dumps({"hooks": {e: [{"hooks": [hook]}] for e in EVENTS}}))
        sys.exit(0)
    sys.exit(run("gemini", select))
