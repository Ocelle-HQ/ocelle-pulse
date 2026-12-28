# SPDX-License-Identifier: EUPL-1.2
"""Opt-in rootless Docker rehearsal for a verified Linux x64 Pulse archive."""
import argparse
from contextlib import ExitStack
import json
import os
from pathlib import Path
import re
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import time
import uuid

HERE = Path(__file__).resolve().parent
SHARED = HERE.parent / "quarkus"
sys.path.insert(0, str(SHARED))
import bundle
from office import PROJECT, SOURCE, require

LIMITS = ["--pull=never", "--log-driver=none", "--read-only", "--cap-drop=ALL", "--security-opt=no-new-privileges"]
RUN = ["run", "--rm", *LIMITS]
LOCAL = [*RUN, "--network=none"]
LABEL = "org.opencontainers.image.revision="
FRAME = rb"(SessionStart|UserPromptSubmit|Stop)\t[0-9a-f]{32}\n"


def docker(*args, timeout=30):
    return subprocess.check_output(["docker", *args], text=True, timeout=timeout).strip()


def local_engine():
    endpoint = os.getenv("DOCKER_HOST")
    if not endpoint or os.getenv("DOCKER_CONTEXT"):
        endpoint = docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
    require(endpoint.startswith("unix:///") and Path(endpoint[7:]).is_socket(),
            "Choose a local Docker Unix socket")
    require(not any(os.getenv(k) for k in ("BUILDX_BUILDER", "BUILDKIT_HOST")),
            "Use the engine's default builder")
    os.environ.pop("DOCKER_CONTEXT", None)
    os.environ["DOCKER_HOST"] = endpoint


def terminate(proc, name):
    if proc.poll() is None:
        try:
            docker("rm", "-f", name, timeout=5)
        finally:
            if proc.poll() is None:
                proc.kill()


def discard(*args):
    subprocess.run(["docker", *args], timeout=20, stdout=subprocess.DEVNULL, check=True)


def build(stack, context, recipe, tag, revision):
    base = next(s.split()[1] for s in (HERE / recipe).read_text().splitlines() if s.startswith("FROM "))
    require(re.fullmatch(r"[\w./:-]+@sha256:[0-9a-f]{64}", base), "Unpinned base")
    docker("image", "inspect", base, "--format", "{{.Id}}")
    labels = ["--label", LABEL + revision] if recipe == "Dockerfile" else []
    docker("build", "--builder=default", "--network=none", "--pull=false", *labels,
           "--label", "dev.ocelle.rehearsal=" + tag.split(":")[1],
           "--tag", tag, "-f", str(HERE / recipe), str(context), timeout=100)
    stack.callback(discard, "image", "rm", tag)
    image = docker("image", "inspect", tag, "--format", "{{.Id}}")
    require(re.fullmatch(r"sha256:[0-9a-f]{64}", image), "Image unavailable")
    print(tag.split(":")[1], base, image, flush=True)
    return image


def inventory(image, directory):
    metadata = json.loads(docker("image", "inspect", image))[0]
    config = metadata["Config"]
    require(config["User"] == "10001:10001" and not config.get("ExposedPorts"), "Unexpected image defaults")
    history = docker("history", "--no-trunc", "--format", "{{.CreatedBy}}", image)
    for marker in ("read.token", "presence.db", "PULSE_", PROJECT, SOURCE, "UserPromptSubmit"):
        require(marker not in history + json.dumps(config), "Runtime material in image")
    (directory / "history.txt").write_text(history + "\n")
    print("Image bytes", metadata["Size"], flush=True)
    listing = docker(*LOCAL, "--entrypoint=sh", image, "-ec",
                     'test -s LICENSE && test -s sbom.cdx.json && test -d notices && '
                     'test -d "$JAVA_HOME/legal" && java -version && dpkg-query -W && '
                     'find notices "$JAVA_HOME/legal" /usr/share/doc -type f | sort')
    (directory / "inventory.txt").write_text(listing + "\n")


def command(name, handoff):
    return [*LOCAL, "--name", name, "--tmpfs=/tmp:rw,exec,nosuid,nodev,size=32m,mode=1777",
            "-v", handoff + ":/handoff", "-e", "PULSE_API=true", "-e", "PULSE_PROJECT=" + PROJECT,
            "-e", "PULSE_RUN_DIR=/handoff/run"]


def wait_ready(proc, log, start):
    while proc.poll() is None and time.monotonic() - start < 25:
        output = log.read_bytes()
        match = re.search(rb"Listening on: http://127\.0\.0\.1:(\d+)", output)
        if match and b"Profile prod activated." in output:
            return int(match[1])
        time.sleep(.05)
    raise SystemExit("Service did not start")


def external_control(name, port):
    settings = json.loads(docker("inspect", name))[0]["HostConfig"]
    require(settings["ReadonlyRootfs"] and settings["NetworkMode"] == "none"
            and not settings["PortBindings"], "Unexpected root or ingress")
    with socket.socket() as connection:
        connection.settimeout(2)
        require(connection.connect_ex(("127.0.0.1", port)) != 0, "Host reached service port")


def colocated(name, handoff, proof, client, mode, port, writer):
    child = name + "-client"
    args = [*RUN, "--name", child, "--network=container:" + name, "-v", handoff + ":/handoff:ro",
            "-v", proof + ":/proof", client, mode, str(port)]
    with subprocess.Popen(["docker", *args], stdout=subprocess.PIPE) as proc:
        try:
            for line in proc.stdout:
                if re.fullmatch(FRAME, line):
                    require(mode == "write", "Unexpected producer")
                    writer.write(line)
                    writer.flush()
                else:
                    require(re.fullmatch(rb"10 sessions, (6|10) busy\n", line), "Unexpected client output")
                    print(line.decode().strip(), flush=True)
            require(proc.wait(timeout=10) == 0, "Client checks failed")
        finally:
            terminate(proc, child)


def exercise(image, client, name, handoff, proof, data, mode, log):
    args = command(name, handoff)
    if mode == "fallback":
        args += ["-e", "PULSE_STORE=memory"]
    else:
        args += ["-v", data + ":/state", "-e", "PULSE_STORE=sqlite", "-e", "PULSE_DATA_DIR=/state"]
    if mode == "write":
        args += ["-i", "-e", "PULSE_STDIN_SOURCE=" + SOURCE]
    start = time.monotonic()
    with log.open("wb") as stream, subprocess.Popen(
            ["docker", *args, image], stdin=subprocess.PIPE, stdout=stream, stderr=subprocess.STDOUT) as proc:
        try:
            port = wait_ready(proc, log, start)
            print(f"{mode} startup {time.monotonic() - start:.2f}s", flush=True)
            external_control(name, port)
            colocated(name, handoff, proof, client, mode, port, proc.stdin)
            if mode == "restart":
                docker("exec", name, "chmod", "000", "/state")
                try:
                    colocated(name, handoff, proof, client, "unavailable", port, None)
                finally:
                    docker("exec", name, "chmod", "700", "/state")
                colocated(name, handoff, proof, client, "recovered", port, None)
                print("Authenticated 503 during outage, then healthy again", flush=True)
            status = docker("exec", name, "cat", "/proc/1/status")
            require(re.search(r"^Uid:\s+10001\s+10001\b", status, re.M), "Unexpected process owner")
            print(re.search(r"VmHWM:.*", status)[0], flush=True)
            docker("stop", "--signal=SIGTERM", "--timeout=12", name)
            require(proc.wait(timeout=15) in (0, 143), "Unclean shutdown")
        finally:
            terminate(proc, name)
    output = log.read_bytes()
    require(b"Pulse stopped" in output, "Missing shutdown callback")
    for marker in (PROJECT, SOURCE, "UserPromptSubmit", "read.token"):
        require(marker.encode() not in output, "Unexpected service output")
    docker(*LOCAL, "-v", handoff + ":/handoff:ro", client, "cleanup", "0")
    print(mode, "authenticated, isolated, stopped and cleaned up", flush=True)


def reject_permissions(image, name, handoff):
    args = [*command(name, handoff), "--tmpfs=/state:mode=0755", "-e", "PULSE_STORE=sqlite",
            "-e", "PULSE_DATA_DIR=/state", image]
    try:
        result = subprocess.run(["docker", *args], capture_output=True, timeout=25)
    except subprocess.TimeoutExpired:
        docker("rm", "-f", name)
        raise SystemExit("Unsafe storage startup did not terminate") from None
    output = result.stdout + result.stderr
    require(result.returncode != 0 and b"Cannot start Pulse host" in output
            and b"Pulse supervised ready" not in output, "Unsafe storage control failed")
    print("Unsafe SQLite permissions prevented startup", flush=True)


def rehearse(archive, digest, revision):
    start = time.monotonic()
    prefix = "pulse-test-" + uuid.uuid4().hex[:12]
    with tempfile.TemporaryDirectory() as work, ExitStack() as stack:
        root = Path(work)
        app = root / "service"
        bundle.verify(archive, digest, revision, app / "candidate")
        local_engine()
        require("name=rootless" in json.loads(docker("info", "--format", "{{json .SecurityOptions}}")),
                "Use a rootless engine")
        checks = root / "client"
        checks.mkdir()
        for source in [HERE / "client.py", *(SHARED / file for file in
                      ("api.py", "office.py", "smoke.py", "supervision.py"))]:
            shutil.copyfile(source, checks / source.name)
        client = build(stack, checks, "Clientfile", prefix + ":client", revision)
        first = build(stack, app, "Dockerfile", prefix + ":baseline", revision)
        second = build(stack, app, "Dockerfile", prefix + ":candidate", revision)
        require(first != second, "Rollback requires distinct image IDs")
        evidence = Path("build/oci") / prefix
        evidence.mkdir(parents=True)
        inventory(second, evidence)
        context = dict(revision=revision, archiveSha256=digest, baseline=first, candidate=second, client=client)
        (evidence / "images.json").write_text(json.dumps(context, indent=2) + "\n")
        shutil.copyfile(app / "candidate/sbom.cdx.json", evidence / "sbom.cdx.json")
        volumes = []
        for _ in range(3):
            volume = docker("volume", "create")
            stack.callback(discard, "volume", "rm", volume)
            volumes.append(volume)
        for mode, image in (("write", first), ("restart", second), ("fallback", first)):
            exercise(image, client, prefix, *volumes, mode, root / "service.log")
        reject_permissions(second, prefix, volumes[0])
        print("Evidence", evidence)
    print(f"Finished in {time.monotonic() - start:.1f}s")


def abort(*_):
    raise SystemExit("Rehearsal interrupted")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("digest")
    parser.add_argument("revision")
    signal.signal(signal.SIGTERM, abort)
    signal.signal(signal.SIGALRM, abort)
    signal.alarm(360)
    rehearse(**vars(parser.parse_args()))
