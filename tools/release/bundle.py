# SPDX-License-Identifier: EUPL-1.2
"""Build a deterministic Linux JVM bundle or verify one against a trusted digest."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[2]
REPO = "https://github.com/Ocelle-HQ/ocelle-pulse"
LAUNCHER = "dev/ocelle/pulse/launch/Pulse.class"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def encode(value):
    return (json.dumps(value, sort_keys=True, indent=2) + "\n").encode()


def revision():
    return subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()


def inventory(files):
    components = []
    for path, data in sorted(files.items()):
        if not path.startswith("lib/"):
            continue
        match = re.fullmatch(r"lib/(pulse-local|pulse-domain|jackson-core)-(\d.*)\.jar", path)
        if not match:
            raise ValueError("Review license and component metadata before adding a runtime dependency")
        name, version = match.groups()
        jackson = name == "jackson-core"
        group = "com.fasterxml.jackson.core" if jackson else "dev.ocelle.pulse"
        components.append({"type": "library", "group": group, "name": name, "version": version,
                           "purl": f"pkg:maven/{group}/{name}@{version}",
                           "hashes": [{"alg": "SHA-256", "content": sha(data)}],
                           "licenses": [{"license": {"id": "Apache-2.0" if jackson else "EUPL-1.2"}}]})
    if sorted(c["name"] for c in components) != ["jackson-core", "pulse-domain", "pulse-local"]:
        raise ValueError("Incomplete or ambiguous JVM classpath")
    return {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1, "components": components}


def build():
    libs = ROOT / "pulse-local/build/runtime"
    files = {"lib/" + jar.name: jar.read_bytes() for jar in libs.glob("*.jar")}
    bom = inventory(files)
    with ZipFile(next(libs.glob("pulse-local-*.jar"))) as jar:
        jar.getinfo(LAUNCHER)
    with ZipFile(next(libs.glob("jackson-core-*.jar"))) as jar:
        for name in jar.namelist():
            if name.startswith("META-INF/") and name.endswith(("LICENSE", "NOTICE")):
                files["licenses/jackson/" + Path(name).name] = jar.read(name)
    for name in ("LICENSE", "docs/local-service.md", "docs/distribution.md", "docs/observations.md",
                 "contracts/fixtures/claude/cli-2.1.358.tsv", "contracts/fixtures/claude/lifecycle.tsv",
                 "contracts/events/v1/observation.json", "contracts/events/v1/examples/start.json",
                 "contracts/events/v1/examples/rejected-private-field.json",
                 "docs/claude.md", "tools/claude/claude_hook.py", "tools/claude/hook_runner.py"):
        files[name] = (ROOT / name).read_bytes()
    commit = revision()
    version = next(c["version"] for c in bom["components"] if c["name"] == "pulse-local")
    files["sbom.cdx.json"] = encode(bom)
    files["SOURCE"] = f"{REPO}/tree/{commit}\n".encode()
    output = ROOT / "build/distribution"
    output.mkdir(parents=True, exist_ok=True)
    artifact = output / f"ocelle-pulse-{version}-{commit[:12]}-linux.zip"
    with ZipFile(artifact, "w") as archive:
        for name, data in sorted(files.items()):
            archive.writestr(ZipInfo(name), data)
    digest = sha(artifact.read_bytes())
    (output / "SHA256SUMS").write_text(f"{digest}  {artifact.name}\n")
    (output / "provenance.json").write_bytes(encode(statement(artifact.name, digest, commit)))
    print(artifact.name, digest)


def statement(name, digest, commit):
    return {"_type": "https://in-toto.io/Statement/v1",
            "subject": [{"name": name, "digest": {"sha256": digest}}],
            "predicateType": REPO + "/distribution/v1",
            "predicate": {"repository": REPO, "revision": commit, "build": "tools/release/rehearse.sh",
                          "platform": "linux-java25"}}


def verify(artifact, digest, commit):
    if not re.fullmatch("[0-9a-f]{40}", commit) or sha(artifact.read_bytes()) != digest:
        raise ValueError("Unexpected revision format or archive digest")
    proof = json.loads(artifact.with_name("provenance.json").read_bytes())
    if proof != statement(artifact.name, digest, commit):
        raise ValueError("Provenance does not match expected source and artifact")
    with ZipFile(artifact) as archive:
        names = archive.namelist()
        if len(set(names)) != len(names) or any(Path(n).is_absolute() or ".." in Path(n).parts for n in names):
            raise ValueError("Invalid archive paths")
        if archive.read("SOURCE") != f"{REPO}/tree/{commit}\n".encode():
            raise ValueError("Wrong source revision")
        libraries = {n: archive.read(n) for n in names if n.startswith("lib/")}
        if inventory(libraries) != json.loads(archive.read("sbom.cdx.json")):
            raise ValueError("SBOM does not describe the runtime")
        for name in ("LICENSE", "licenses/jackson/LICENSE", "licenses/jackson/NOTICE"):
            archive.getinfo(name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify", nargs=3, metavar=("ZIP", "SHA256", "COMMIT"))
    args = parser.parse_args()
    if args.verify:
        verify(Path(args.verify[0]), *args.verify[1:])
        print("Verified archive, source revision, provenance and JVM inventory")
    else:
        build()
