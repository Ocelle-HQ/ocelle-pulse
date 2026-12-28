# SPDX-License-Identifier: EUPL-1.2
"""Verify the packaged bootstrap on Linux with no configured transport."""
from pathlib import Path
import os
import signal
import subprocess
import tempfile
import time


def check_network(pid):
    """Match the process's descriptor inodes to its network namespace."""
    root = Path(f"/proc/{pid}")
    sockets = set()
    for fd in (root / "fd").iterdir():
        try:
            sockets.add(str(fd.readlink()))
        except FileNotFoundError:
            continue  # Closed while enumerating.
    for name in ("tcp", "tcp6", "udp", "udp6"):
        for line in (root / "net" / name).read_text().splitlines()[1:]:
            inode = line.split()[9]
            if f"socket:[{inode}]" in sockets:
                raise SystemExit("Unexpected network socket")


def smoke():
    jar = Path("pulse-quarkus/build/quarkus-app/quarkus-run.jar").resolve(strict=True)
    with tempfile.TemporaryDirectory() as work:
        log = Path(work, "bootstrap.log")
        with log.open("wb") as stream, subprocess.Popen(
            ["java", "-jar", str(jar)], cwd=work, stdin=subprocess.DEVNULL,
            env={k: v for k, v in os.environ.items() if not k.startswith("PULSE_")},
            stdout=stream, stderr=subprocess.STDOUT,
        ) as proc:
            try:
                deadline = time.monotonic() + 15
                while True:
                    output = log.read_bytes()
                    if b"Pulse ready: 0" in output and b"Profile prod activated." in output:
                        break
                    if proc.poll() is not None or time.monotonic() > deadline:
                        raise SystemExit("Packaged Pulse failed to report readiness")
                    time.sleep(0.05)
                check_network(proc.pid)
                proc.terminate()
                code = proc.wait(timeout=10)
                if code not in (0, 128 + signal.SIGTERM) or b"Pulse stopped" not in log.read_bytes():
                    raise SystemExit("Unclean exit")
                print(f"Pulse ready, zero TCP/UDP sockets at readiness, clean stop, exit {code}")
            finally:
                if proc.poll() is None:
                    proc.kill()


if __name__ == "__main__":
    smoke()
