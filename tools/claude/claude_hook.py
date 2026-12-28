# SPDX-License-Identifier: EUPL-1.2
"""Opt-in Claude Code 2.1.358 hook. Generate the transient overlay with --settings."""
import json
from pathlib import Path
import re
import shlex
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from hook_runner import run

PARENT = ("SessionStart", "UserPromptSubmit", "Stop", "SessionEnd")
CHILD = ("SubagentStart", "SubagentStop")
SESSION_ID = re.compile(r"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
AGENT_ID = re.compile(r"[A-Za-z0-9_-]{1,64}")


def select(data: dict) -> tuple[str, ...] | None:
    event = data.get("hook_event_name")
    session = data.get("session_id")
    if not isinstance(session, str) or not SESSION_ID.fullmatch(session):
        return None
    if event in PARENT and "agent_id" not in data:
        return event, session
    agent = data.get("agent_id")
    if event in CHILD and isinstance(agent, str) and AGENT_ID.fullmatch(agent):
        return event, session, agent
    return None


def settings() -> dict:
    argv = [sys.executable, "-IB", str(Path(__file__).resolve())]
    command = {"type": "command", "command": shlex.join(argv), "timeout": 2}
    return {"hooks": {event: [{"hooks": [command]}] for event in PARENT + CHILD}}


if __name__ == "__main__":
    if sys.argv[1:] == ["--settings"]:
        print(json.dumps(settings()))
    else:
        raise SystemExit(run("claude", select))
