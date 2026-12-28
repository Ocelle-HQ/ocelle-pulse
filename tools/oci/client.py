# SPDX-License-Identifier: EUPL-1.2
"""Colocated synthetic client. Only the test supervisor receives the projected frames."""
import json
from pathlib import Path
import stat
import sys

from office import PATH, check_routes, exercise, request, require

TOKEN = Path("/handoff/run/read.token")
PROOF = Path("/proof/previous")


def verify(mode, port):
    if mode == "cleanup":
        require(not TOKEN.parent.exists(), "Stale grant directory")
        return
    require(stat.S_IMODE(TOKEN.stat().st_mode) == 0o600, "Insecure grant mode")
    require(stat.S_IMODE(TOKEN.parent.stat().st_mode) == 0o700, "Insecure handoff")
    grant = TOKEN.read_text()
    if mode == "write":
        before = exercise(port, grant, sys.stdout.buffer.write)
        PROOF.write_text(json.dumps([grant, before["cursor"], before["revision"]]))
    elif mode == "restart":
        old, cursor, revision = json.loads(PROOF.read_text())
        request(port, PATH, 401, old)
        request(port, PATH + "/events", 409, grant, headers=[("Last-Event-ID", cursor)])
        after = check_routes(port, grant)
        require(after["revision"] >= revision and len(after["sessions"]) == 10 and
                sum(s["activity"] == "busy" for s in after["sessions"]) == 6, "Recovery failed")
        PROOF.unlink()
    elif mode == "unavailable":
        request(port, PATH, 503, grant)
    elif mode == "recovered":
        check_routes(port, grant)
    elif mode == "fallback":
        require(not check_routes(port, grant)["sessions"], "Expected isolated memory store")
    else:
        raise SystemExit("Unknown test")


if __name__ == "__main__":
    verify(sys.argv[1], int(sys.argv[2]))
