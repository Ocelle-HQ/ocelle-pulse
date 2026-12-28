# SPDX-License-Identifier: EUPL-1.2
"""Exercise a Linux host from outside the service. No Gradle or network downloads."""
import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time

from api import bound_port, request, require

PROJECT = "a" * 32
SOURCE = "b" * 32
PATH = "/v2/presence"


def snapshot(port, grant):
    return json.loads(request(port, PATH, 200, grant))


def check_routes(port, grant):
    request(port, PATH, 401)
    request(port, PATH, 403, grant, headers=[("X-Pulse-Project", "other")])
    request(port, PATH, 405, grant, "POST")
    for path in ("/q/health", "/q/metrics", "/q/openapi", "/v1/presence"):
        request(port, path, 404, grant)
    current = snapshot(port, grant)
    cursor = ("Last-Event-ID", current["cursor"])
    frame = request(port, PATH + "/events", 200, grant, headers=[cursor])
    require(frame == b"retry: 3000\n: current\n\n", "Unexpected SSE response")
    return current


def exercise(port, grant, send):
    """send takes one projected frame including its LF terminator."""
    require(not check_routes(port, grant)["sessions"], "Use a fresh store")

    def emit(event, desk):
        send(f"{event}\t{desk:032x}\n".encode())

    def wait_for(busy):
        deadline = time.monotonic() + 10
        while True:
            sessions = snapshot(port, grant)["sessions"]
            if len(sessions) == 10 and sum(s["activity"] == "busy" for s in sessions) == busy:
                print(f"10 sessions, {busy} busy", flush=True)
                return
            require(time.monotonic() < deadline, "Unexpected office state")
            time.sleep(.05)

    for i in range(1, 11):
        emit("SessionStart", i)
        emit("UserPromptSubmit" if i <= 6 else "Stop", i)
    wait_for(6)
    for i in range(7, 11):
        emit("UserPromptSubmit", i)
    wait_for(10)
    for i in range(7, 11):
        emit("Stop", i)
    wait_for(6)
    return snapshot(port, grant)


@contextmanager
def launch(command, home, producer):
    run = home / "run"
    env = dict(PATH=os.environ["PATH"], PULSE_API="true", PULSE_PROJECT=PROJECT,
               PULSE_STORE="sqlite", PULSE_RUN_DIR=str(run), PULSE_DATA_DIR=str(home / "data"))
    if producer:
        env["PULSE_STDIN_SOURCE"] = SOURCE
    start = time.monotonic()
    with tempfile.TemporaryFile() as output, subprocess.Popen(
            command, cwd=home, env=env, stdin=subprocess.PIPE, stdout=output,
            stderr=subprocess.STDOUT) as proc:
        try:
            while b"Profile prod activated." not in os.pread(output.fileno(), 65536, 0):
                require(proc.poll() is None and time.monotonic() - start < 25, "Host unavailable")
                time.sleep(.02)
            ports = list(bound_port(proc))
            require(len(ports) == 1, "Expected a single loopback port")
            token = run / "read.token"
            grant = token.read_text()
            snapshot(ports[0], grant)
            print(f"First authenticated read in {time.monotonic() - start:.3f}s", flush=True)
            yield proc, ports[0], token, grant
            status = Path(f"/proc/{proc.pid}/status").read_text()
            print(re.search(r"VmHWM:.*", status)[0], flush=True)
            proc.terminate()
            require(proc.wait(timeout=12) in (0, 143), "Unclean shutdown")
            output.seek(0)
            log = output.read()
            require(b"Pulse stopped" in log and not run.exists(), "Stale handoff")
            for marker in (grant, PROJECT, SOURCE, str(home)):
                require(marker.encode() not in log, "Private value in output")
        finally:
            if proc.poll() is None:
                proc.kill()


def rotate(port, token, grant, seconds):
    start = time.monotonic()
    rotations = 0
    while time.monotonic() - start < seconds:
        time.sleep(.5)
        fresh = token.read_text()
        if fresh != grant:
            request(port, PATH, 401, grant)
            grant = fresh
            snapshot(port, grant)
            rotations += 1
            print(f"Rotation {rotations} at {time.monotonic()-start:.1f}s", flush=True)
    require(rotations >= seconds // 65, "Insufficient rotations")
    snapshot(port, grant)


def rehearse(command, seconds):
    with tempfile.TemporaryDirectory() as tmp:
        home = Path(tmp)
        (home / "data").mkdir(mode=0o700)
        with launch(command, home, True) as (proc, port, _, old):
            def send(frame):
                proc.stdin.write(frame)
                proc.stdin.flush()

            before = exercise(port, old, send)
            proc.stdin.close()
        require((home / "data/presence.db").is_file(), "Missing SQLite store")
        with launch(command, home, False) as (_, port, token, grant):
            request(port, PATH, 401, old)
            request(port, PATH + "/events", 409, grant, headers=[("Last-Event-ID", before["cursor"])])
            after = check_routes(port, grant)
            require(after["revision"] >= before["revision"] and len(after["sessions"]) == 10
                    and sum(s["activity"] == "busy" for s in after["sessions"]) == 6, "Recovery failed")
            rotate(port, token, grant, seconds)
    print("Verified restart, read renewal and shutdown")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seconds", type=int, choices=(0, 70, 915), default=915)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    require(bool(args.command), "Supply an absolute launcher command")
    rehearse(args.command, args.seconds)
