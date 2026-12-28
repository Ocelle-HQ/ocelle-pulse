# SPDX-License-Identifier: EUPL-1.2
"""Verify the opt-in packaged API and the actual Linux socket bind."""
import http.client
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time

from supervision import COMMAND, require


def bound_port(process):
    root = Path(f"/proc/{process.pid}")
    sockets = set()
    for fd in (root / "fd").iterdir():
        try:
            sockets.add(str(fd.readlink()))
        except FileNotFoundError:
            continue
    for name in ("tcp", "tcp6"):
        for line in (root / "net" / name).read_text().splitlines()[1:]:
            fields = line.split()
            if fields[3] == "0A" and f"socket:[{fields[9]}]" in sockets:
                address, port = fields[1].split(":")
                require(address in ("0100007F", "0000000000000000FFFF00000100007F"),
                        "Listener exposed outside IPv4 loopback")
                yield int(port, 16)


def request(port, path, status, token=None, method="GET", headers=()):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
    try:
        connection.putrequest(method, path)
        if token:
            connection.putheader("Authorization", "Bearer " + token)
        for key, value in headers:
            connection.putheader(key, value)
        connection.endheaders()
        response = connection.getresponse()
        require(response.status == status, f"Expected {status} for {method} {path}, got {response.status}")
        require(response.getheader("Cache-Control") == "no-store", "Missing cache policy")
        if status == 200 and path.endswith("/events"):
            require(response.will_close, "Expected finite connection")
        body = response.read()
        if status != 200:
            require(not body, "Unexpected error body")
        return body
    finally:
        connection.close()


def verify():
    with tempfile.TemporaryDirectory() as work:
        run = Path(work) / "run"
        env = {k: v for k, v in os.environ.items() if not k.startswith("PULSE_")}
        env.update(PULSE_API="true", QUARKUS_HTTP_HOST="0.0.0.0")
        orphan = subprocess.run(COMMAND, cwd=work, env=env, stdin=subprocess.DEVNULL,
                                capture_output=True, timeout=15, check=False)
        require(orphan.returncode != 0 and b"REST requires explicit supervised startup" in
                orphan.stdout + orphan.stderr, "REST started outside supervision")
        env.update(PULSE_PROJECT="demo", PULSE_STORE="memory", PULSE_RUN_DIR=str(run))
        with tempfile.TemporaryFile() as output, subprocess.Popen(
            COMMAND, cwd=work, env=env, stdin=subprocess.DEVNULL,
            stdout=output, stderr=subprocess.STDOUT,
        ) as process:
            try:
                deadline = time.monotonic() + 15
                while b"Profile prod activated." not in os.pread(output.fileno(), 65536, 0):
                    require(process.poll() is None and time.monotonic() < deadline, "Cannot start REST host")
                    time.sleep(0.05)
                ports = list(bound_port(process))
                require(len(ports) == 1, "Expected exactly one API listener")
                port = ports[0]
                marker = f"Listening on: http://127.0.0.1:{port}".encode()
                require(marker in os.pread(output.fileno(), 65536, 0), "Incorrect port handoff")
                token = (run / "read.token").read_text()
                path = "/v2/presence"
                for denied in ("/q/openapi", "/q/swagger-ui", "/q/dev-ui", "/v1/presence", path + "?x=1"):
                    request(port, denied, 404)
                for denied in ("/q/health", "/q/health/live", "/q/health/ready", "/q/health/started",
                               "/q/metrics", "/health", "/metrics"):
                    request(port, denied, 404)
                    request(port, denied, 404, token)
                for method in ("HEAD", "OPTIONS", "POST", "PUT", "DELETE"):
                    request(port, path, 405, token, method)
                request(port, path, 401)
                request(port, path, 401, token, headers=[("Authorization", "Bearer " + token)])
                request(port, path, 403, token, headers=[("X-Pulse-Project", "other")])
                request(port, path, 403, token, headers=[("X-Pulse-Project", "demo")] * 2)
                request(port, path + "/events", 403, token, headers=[("X-Pulse-Project", "other")])
                request(port, path + "/events", 409, token)
                body = request(port, path, 200, token)
                snapshot = json.loads(body)
                require(snapshot["sessions"] == [], "Fresh project was not empty")
                cursor = ("Last-Event-ID", snapshot["cursor"])
                request(port, path + "/events", 409, token, headers=[cursor, cursor])
                frame = request(port, path + "/events", 200, token, headers=[cursor])
                require(frame == b"retry: 3000\n: current\n\n", "Unexpected current event")
                process.terminate()
                require(process.wait(timeout=10) in (0, 143), "Unclean shutdown")
                output.seek(0)
                require(token.encode() not in output.read(), "Leaked grant")
                require(not run.exists(), "Stale handoff")
            finally:
                if process.poll() is None:
                    process.kill()
    print("Verified private API, method, scope, authentication and route controls")


if __name__ == "__main__":
    verify()
