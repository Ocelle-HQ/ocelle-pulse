# SPDX-License-Identifier: EUPL-1.2
"""Verify the archive before unpacking and exercise an offline A/B switch."""
from contextlib import contextmanager
import http.client
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
from urllib.parse import urlparse
from zipfile import ZipFile

from bundle import ROOT, revision, verify


def check(condition, message):
    if not condition:
        raise ValueError(message)


@contextmanager
def must_reject():
    try:
        yield
    except ValueError:
        return
    raise AssertionError("Invalid bundle was accepted")


def launch(directory, run):
    process = subprocess.Popen(
        ["java", "-cp", "lib/*", "dev.ocelle.pulse.launch.Pulse",
         "--run-dir", str(run), "--seconds", "30"], cwd=directory,
        env={"PATH": os.environ["PATH"], "HOME": str(directory)},
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        handoff = run / "connection.properties"
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline and process.poll() is None:
            if handoff.exists():
                fields = dict(line.split("=", 1) for line in handoff.read_text().splitlines()
                              if "=" in line and not line.startswith("#"))
                if fields.get("uri") and fields.get("token"):
                    break
            time.sleep(0.05)
        else:
            raise RuntimeError("No complete local handoff")
        check(handoff.stat().st_mode & 0o777 == 0o600, "Unexpected handoff permissions")
        check(not (run / "claude.sock").exists(), "Unexpected collector")
        uri = urlparse(fields["uri"])
        check(uri.hostname == "127.0.0.1" and uri.port and uri.path == "/v2/presence", "Unexpected endpoint")
        for allowed in (False, True):
            client = http.client.HTTPConnection("127.0.0.1", uri.port, timeout=4)
            try:
                headers = {"Authorization": "Bearer " + fields["token"]} if allowed else {}
                client.request("GET", uri.path, headers=headers)
                response = client.getresponse()
                check(response.status == (200 if allowed else 401), "Unexpected authorization result")
                if allowed:
                    body = json.load(response)
                    check(body["revision"] == 0 and not body["sessions"], "Expected an empty store")
            finally:
                client.close()
    finally:
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=8)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
                raise
    check(not run.exists(), "Runtime files left behind")


def main():
    folder = ROOT / "build/distribution"
    digest, filename = (folder / "SHA256SUMS").read_text().split()
    archive = folder / filename
    commit = revision()
    verify(archive, digest, commit)
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        altered = root / filename
        altered.write_bytes(archive.read_bytes() + b"changed")
        with must_reject():
            verify(altered, digest, commit)
        with must_reject():
            verify(archive, digest, "0" * 40)
        with ZipFile(archive) as source:
            for slot in ("A", "B"):
                source.extractall(root / slot)
        for slot in ("A", "B", "A"):
            launch(root / slot, root / "runtime")
    print("Digest and revision controls, offline A/B/A launch, authorization and cleanup passed")


if __name__ == "__main__":
    main()
