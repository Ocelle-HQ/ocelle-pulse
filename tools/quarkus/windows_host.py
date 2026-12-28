# SPDX-License-Identifier: EUPL-1.2
"""Run only from a new private NTFS working directory with a verified application."""
from contextlib import contextmanager
import os
from pathlib import Path
import re
import subprocess
import sys
import time

from api import request, require
from office import PATH, PROJECT, SOURCE, check_routes, snapshot

HANDLE = "c" * 32


@contextmanager
def stage(name):
    # Never forward a private path, a grant, process output or an exception to CI.
    try:
        yield
    except (Exception, SystemExit):
        print("FAIL", name, flush=True)
        raise
    print("PASS", name, flush=True)


def check_listener(table, pid, port):
    listeners = []
    for line in table.splitlines():
        row = line.split()
        if len(row) == 5 and row[0] == "TCP" and row[-1] == str(pid) and row[3] == "LISTENING":
            listeners.append(row[1])
    require(listeners == [f"127.0.0.1:{port}"], "Expected one private listener")


def listener(proc, port):
    exe = Path(os.environ["SystemRoot"]) / "System32/netstat.exe"
    table = subprocess.check_output([exe, "-ano"], timeout=8)
    check_listener(table.decode("ascii", "replace"), proc.pid, port)
    require(proc.poll() is None, "Host exited")


def ready(proc, log, run):
    deadline = time.monotonic() + 30
    while True:
        output = log.read_bytes()
        require(proc.poll() is None and time.monotonic() < deadline, "Not ready")
        if b"Profile prod activated." in output:
            break
        time.sleep(.1)
    require(b"Pulse supervised ready" in output and (run / "keep.running").is_file(), "No supervisor")
    match, = re.findall(rb"Listening on: http://127\.0\.0\.1:(\d+)", output)
    port = int(match)
    listener(proc, port)
    return port


def shared_reader(token):
    # The ordinary Python open() on Windows does not grant FILE_SHARE_DELETE.
    import _winapi
    import msvcrt
    share_read_write_delete = 1 | 2 | 4
    handle = _winapi.CreateFile(str(token), _winapi.GENERIC_READ, share_read_write_delete,
                                0, _winapi.OPEN_EXISTING, 0, 0)
    try:
        fd = msvcrt.open_osfhandle(handle, os.O_RDONLY | os.O_BINARY)
    except OSError:
        _winapi.CloseHandle(handle)
        raise
    return os.fdopen(fd, "rb", buffering=0)


def read_grant(token):
    with shared_reader(token) as reader:
        grant = reader.read()
    require(re.fullmatch(rb"[A-Za-z0-9_-]{43}", grant), "Malformed grant")
    return grant.decode("ascii")


def rotate(proc, port, token, old):
    with shared_reader(token) as held:
        require(held.read() == old.encode(), "Reader missed original grant")
        deadline = time.monotonic() + 90
        while True:
            require(proc.poll() is None and time.monotonic() < deadline, "Rotation unavailable")
            fresh = read_grant(token)
            if fresh != old:
                break
            time.sleep(.5)
        listener(proc, port)
        request(port, PATH, 401, old)
        snapshot(port, fresh)
        held.seek(0)
        require(held.read() == old.encode(), "Grant changed in place")
        return fresh


def produce(proc, port, grant):
    require(not snapshot(port, grant)["sessions"], "Expected empty state")
    for event in ("SessionStart", "UserPromptSubmit"):
        proc.stdin.write(f"{event}\t{HANDLE}\n".encode())
        proc.stdin.flush()
    proc.stdin.close()
    deadline = time.monotonic() + 10
    while time.monotonic() < deadline:
        current = snapshot(port, grant)
        sessions = current["sessions"]
        if len(sessions) == 1 and sessions[0]["activity"] == "busy" and current["revision"] > 0:
            return current
        time.sleep(.1)
    raise RuntimeError("Producer did not update state")


def recover(port, grant, old, before):
    request(port, PATH, 401, old)
    request(port, PATH + "/events", 409, grant, headers=[("Last-Event-ID", before["cursor"])])
    current = check_routes(port, grant)
    require(current["revision"] >= before["revision"] and len(current["sessions"]) == 1
            and current["sessions"][0]["activity"] == "busy", "State not recovered")


def stop(proc, run, log, grants):
    require(proc.poll() is None, "Exited before stop")
    (run / "keep.running").unlink()
    require(proc.wait(timeout=12) == 0, "Unclean shutdown")
    output = log.read_bytes()
    require(b"Pulse stopped" in output and not run.exists(), "Incomplete cleanup")
    for marker in (*grants, PROJECT, SOURCE, HANDLE, str(run.parent)):
        require(marker.encode() not in output, "Private value in output")


def start(app, mode, run, log):
    env = {k: os.environ[k] for k in ("SystemRoot", "PATH", "TEMP", "TMP", "USERPROFILE")}
    env.update(PULSE_PROJECT=PROJECT, PULSE_API="true", PULSE_RUN_DIR=str(run),
               PULSE_STORE="memory" if mode == "memory" else "sqlite")
    if mode != "memory":
        data = run.parent / "data"
        if mode == "sqlite":
            data.mkdir()
        env["PULSE_DATA_DIR"] = str(data)
    if mode != "restart":
        env["PULSE_STDIN_SOURCE"] = SOURCE
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    with log.open("xb") as output:
        return subprocess.Popen([java, "--enable-native-access=ALL-UNNAMED", "-jar", app / "quarkus-run.jar"],
                                env=env, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)


def launch(app, mode, previous=None):
    run = Path.cwd() / (mode + " run")
    log = Path.cwd() / (mode + ".log")
    token = run / "read.token"
    proc = None
    try:
        with stage(mode + "-start"):
            proc = start(app, mode, run, log)
            port = ready(proc, log, run)
            grant = read_grant(token)
        grants = [grant]
        if previous is None:
            with stage(mode + "-http"):
                require(check_routes(port, grant)["sessions"] == [], "Unexpected sessions")
            with stage(mode + "-rotation"):
                grants.append(rotate(proc, port, token, grant))
            with stage(mode + "-producer"):
                before = produce(proc, port, grants[-1])
        else:
            with stage("restart-recovery"):
                recover(port, grant, *previous)
        with stage(mode + "-stop"):
            stop(proc, run, log, grants)
            if mode == "sqlite":
                require((run.parent / "data/presence.db").is_file(), "Missing database")
        if previous is None:
            return grants[-1], before
    finally:
        if proc is not None:
            if proc.poll() is None:
                proc.kill()  # Failure cleanup only. Never count forced termination as a stop.
                proc.wait(timeout=10)
            proc.stdin.close()


def main():
    try:
        app = Path(sys.argv[1]).resolve(strict=True)
        launch(app, "memory")
        previous = launch(app, "sqlite")
        launch(app, "restart", previous)
    except (Exception, SystemExit):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
