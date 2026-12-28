# SPDX-License-Identifier: EUPL-1.2
"""Exercise a supervised JVM from a separate trusted process on Linux."""
from pathlib import Path
import os
import re
import stat
import subprocess
import tempfile
import time

from smoke import check_network

JAR = Path("pulse-quarkus/build/quarkus-app/quarkus-run.jar").resolve()
COMMAND = ["java", "--enable-native-access=ALL-UNNAMED", "-jar", str(JAR)]


def require(condition, explanation):
    if not condition:
        raise SystemExit(explanation)


GENERIC = b"Cannot start Pulse host"
INVALID = GENERIC + b" [invalid-configuration]"


def launch(parent, mode, refusal=None):
    run = parent / "run"
    handoff = run / "read.token"
    data = parent / "data"
    env = {key: value for key, value in os.environ.items() if not key.startswith("PULSE_")}
    env.update(PULSE_PROJECT="private-project-marker", PULSE_RUN_DIR=str(run))
    if mode is not None:
        env["PULSE_STORE"] = mode
    if mode == "sqlite":
        env["PULSE_DATA_DIR"] = str(data)
    with tempfile.TemporaryFile() as output, subprocess.Popen(
        COMMAND, cwd=parent, env=env, stdin=subprocess.DEVNULL,
        stdout=output, stderr=subprocess.STDOUT,
    ) as process:
        try:
            if refusal is not None:
                require(process.wait(timeout=15) != 0, "Invalid configuration accepted")
                output.seek(0)
                log = output.read()
                require(b"Pulse supervised ready" not in log, "Failed host reported ready")
                messages = [line[line.index(GENERIC):] for line in log.splitlines() if GENERIC in line]
                require(messages and all(message == refusal for message in messages), "Unexpected startup category")
                for marker in (b"private-project-marker", b"private-mode-marker", b"private-token-marker",
                               b"FileAlreadyExistsException", b"NoSuchFileException", b"IllegalArgumentException"):
                    require(marker not in log, "Private startup detail in output")
                require(os.fsencode(parent) not in log, "Host path in failure output")
                return None
            deadline = time.monotonic() + 15
            while not handoff.is_file() or b"Profile prod activated." not in os.pread(output.fileno(), 65536, 0):
                require(process.poll() is None and time.monotonic() < deadline, "Missing private handoff")
                time.sleep(0.05)
            require(stat.S_IMODE(run.stat().st_mode) == 0o700, "Unexpected directory mode")
            require(stat.S_IMODE(handoff.stat().st_mode) == 0o600, "Unexpected grant mode")
            grant = handoff.read_bytes().strip()
            require(re.fullmatch(rb"[A-Za-z0-9_-]{43}", grant), "Malformed grant")
            check_network(process.pid)
            process.terminate()
            require(process.wait(timeout=10) in (0, 143), "Unclean shutdown")
            output.seek(0)
            log = output.read()
            require(b"Pulse stopped" in log, "Missing shutdown callback")
            require(grant not in log, "Grant in process output")
            require(os.fsencode(parent) not in log, "Host path in process output")
            require(b"private-project-marker" not in log, "Project in process output")
            require(not run.exists(), "Stale runtime directory")
            return grant
        except subprocess.TimeoutExpired:
            raise SystemExit("Packaged host exceeded its lifecycle deadline") from None
        finally:
            if process.poll() is None:
                process.kill()


def verify():
    with tempfile.TemporaryDirectory() as work:
        parent = Path(work)
        run = parent / "run"
        run.mkdir(mode=0o700)
        sentinel = run / "read.token"
        sentinel.write_bytes(b"private-token-marker")
        launch(parent, "memory", refusal=GENERIC)
        require(sentinel.read_bytes() == b"private-token-marker", "Overwrote an existing handoff")
        sentinel.unlink()
        run.rmdir()
        launch(parent, None, refusal=INVALID)
        launch(parent, "private-mode-marker", refusal=INVALID)
        require(not run.exists(), "Startup left private state behind")
        data = parent / "data"
        launch(parent, "sqlite", refusal=GENERIC)
        require(not data.exists() and not run.exists(), "Implicit directory or storage fallback")
        data.mkdir(mode=0o700)
        for mode in ("memory", "sqlite"):
            first = launch(parent, mode)
            if mode == "sqlite":
                db = data / "presence.db"
                identity = db.stat().st_ino
            second = launch(parent, mode)
            require(first != second, "Restart reused a grant")
            if mode == "sqlite":
                require(identity == db.stat().st_ino, "Restart replaced storage")
    print("Both modes passed restart, private handoff, shutdown and refusal checks")


if __name__ == "__main__":
    verify()
