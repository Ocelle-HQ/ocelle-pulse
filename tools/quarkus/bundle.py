# SPDX-License-Identifier: EUPL-1.2
"""Assemble an offline rehearsal from Quarkus fast-JAR output. No publishing or downloads."""
import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[2]
REPO = "https://github.com/Ocelle-HQ/ocelle-pulse"
DEPENDENCIES = "quarkus-app-dependencies.txt"
GENERATED = "quarkus/generated-bytecode.jar"
FIXED = {GENERATED, DEPENDENCIES, "quarkus-run.jar", "quarkus/quarkus-application.dat",
         "quarkus/transformed-bytecode.jar"}
DOCUMENTS = {"LICENSE", "docs/quarkus-bundle.md", "LICENSES/Gradle-Apache-2.0.txt"}
# sha256 of sorted non-Pulse dependency lines, each terminated by LF. Review POM
# declarations (including inherited licenses) and embedded notices before updating.
REVIEWED = "b74c5077a1d4c10a92bf61221350d15c79d10ca05da9c736039cc2411e9b47bf"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def encode(value):
    return (json.dumps(value, sort_keys=True, indent=2) + "\n").encode()


def rekey(data, mapping):
    """Quarkus BytecodeRecorderImpl assigns proxykeyN using a concurrent build counter.
    Rename exact CONSTANT_String values by first encounter across sorted recorder classes.
    Constant pool indices, descriptors, instructions and all non-key bytes stay intact.
    """
    if not data.startswith(bytes.fromhex("cafebabe00000037")):
        raise ValueError("Unexpected Quarkus recorder class version")
    # JVMS 4.4. Long and double constants occupy two indices.
    widths = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4,
              12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    count = int.from_bytes(data[8:10], "big")
    pos, index = 10, 1
    strings, keys = set(), {}
    while index < count:
        tag = data[pos] if pos < len(data) else 0
        pos += 1
        if tag == 1:
            end = pos + 2 + int.from_bytes(data[pos:pos + 2], "big")
            value = data[pos + 2:end]
            if re.fullmatch(rb"proxykey[0-9]+", value):
                keys[index] = (pos, end, value)
            pos = end
        elif tag in widths:
            if tag == 8:
                strings.add(int.from_bytes(data[pos:pos + 2], "big"))
            pos += widths[tag]
        else:
            raise ValueError("Unknown recorder constant")
        index += 2 if tag in (5, 6) else 1
    if (pos + 14 > len(data) or index != count or not keys.keys() <= strings
            or data.count(b"proxykey") != len(keys)):
        raise ValueError("Unexpected recorder key layout")
    result, start = bytearray(), 0
    for pos, end, old in keys.values():
        new = mapping.setdefault(old, f"proxykey{len(mapping)}".encode())
        result.extend(data[start:pos] + len(new).to_bytes(2, "big") + new)
        start = end
    return bytes(result) + data[start:]


def canonical(data):
    out, mapping = BytesIO(), {}
    with ZipFile(BytesIO(data)) as jar, ZipFile(out, "w") as target:
        for name in sorted(jar.namelist()):
            payload = jar.read(name)
            if b"proxykey" in payload:
                if not re.fullmatch(r"io/quarkus/runner/recorded/[^/]+\.class", name):
                    raise ValueError("Unexpected proxy key outside recorder")
                payload = rekey(payload, mapping)
            target.writestr(ZipInfo(name), payload)
    if not mapping:
        raise ValueError("No recorder keys found")
    return out.getvalue()


def licenses(group, name):
    if group == "dev.ocelle.pulse":
        return ["EUPL-1.2"]
    if group == "io.vertx":
        return ["Apache-2.0", "EPL-2.0" if name in ("vertx-core", "vertx-web") else "EPL-1.0"]
    if group in ("jakarta.activation", "jakarta.xml.bind"):
        return ["EDL 1.0"]
    if group in ("jakarta.annotation", "jakarta.interceptor", "jakarta.transaction", "jakarta.el",
                 "jakarta.json", "jakarta.ws.rs", "org.eclipse.parsson"):
        return ["EPL-2.0", "GPL-2.0 with Classpath Exception"]
    return {"org.crac": ["BSD-2-Clause"], "org.hdrhistogram": ["CC0-1.0", "BSD-2-Clause"],
            "org.latencyutils": ["CC0-1.0"], "org.reactivestreams": ["MIT-0"],
            "org.slf4j": ["MIT"]}.get(group, ["Apache-2.0"])


def pins():
    tree = ET.parse(ROOT / "gradle/verification-metadata.xml")
    return {(c.get("group"), c.get("name"), c.get("version"), artifact.get("name"), digest.get("value"))
            for c in tree.findall(".//{*}component") for artifact in c.findall("{*}artifact")
            for digest in artifact.findall("{*}sha256")}


def inventory(files):
    lines = sorted(files[DEPENDENCIES].decode().splitlines())
    external = "".join(line + "\n" for line in lines if not line.startswith("dev.ocelle.pulse:"))
    if sha(external.encode()) != REVIEWED:
        raise ValueError("Review license inventory for changed dependencies")
    trusted, components = pins(), []
    libraries = {path for path in files if path.startswith("lib/")}
    for line in lines:
        group, name, classifier, kind, version = line.split(":")
        filename = f"{name}-{version}.jar"
        paths = {f"lib/{sub}/{group}.{filename}" for sub in ("boot", "main")} & libraries
        if classifier or kind != "jar" or len(paths) != 1:
            raise ValueError("Unexpected dependency layout")
        path = paths.pop()
        libraries.remove(path)
        data = files[path]
        digest = sha(data)
        if group == "dev.ocelle.pulse":
            if name not in ("pulse-domain", "pulse-local", "pulse-sqlite") or not re.fullmatch(r"[\w.-]+", version):
                raise ValueError("Unknown Pulse dependency")
            if data != (ROOT / name / "build/libs" / filename).read_bytes():
                raise ValueError("Pulse module does not match local build")
        elif (group, name, version, filename, digest) not in trusted:
            raise ValueError(f"Unverified dependency {name}")
        components.append({"type": "library", "group": group, "name": name, "version": version,
                           "purl": f"pkg:maven/{group}/{name}@{version}",
                           "hashes": [{"alg": "SHA-256", "content": digest}],
                           "licenses": [{"license": {"name": label}} for label in licenses(group, name)]})
        with ZipFile(BytesIO(data)) as jar:
            for entry in jar.namelist():
                if re.fullmatch(r"(META-INF/)?(license|notice|copying|copyright)[^/]*", entry, re.I):
                    files[f"notices/{group}.{filename}/{entry}"] = jar.read(entry)
    if libraries:
        raise ValueError("Unlisted library")
    return {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1, "components": components}


def statement(name, digest, commit):
    return {"_type": "https://in-toto.io/Statement/v1",
            "subject": [{"name": name, "digest": {"sha256": digest}}],
            "predicateType": REPO + "/quarkus-distribution/v1",
            "predicate": {"repository": REPO, "revision": commit, "build": "tools/quarkus/rehearse.sh",
                          "platform": "linux-java25"}}


def manifest(files):
    return encode({path: sha(data) for path, data in files.items()})


def build(output, commit):
    app = ROOT / "pulse-quarkus/build/quarkus-app"
    files = {path.relative_to(app).as_posix(): path.read_bytes() for path in app.rglob("*") if path.is_file()}
    extra = {path for path in files if not path.startswith("lib/")} - FIXED
    match = re.fullmatch(r"app/pulse-quarkus-([\w.-]+)\.jar", next(iter(extra), ""))
    if not FIXED <= files.keys() or len(extra) != 1 or not match:
        raise ValueError("Unexpected fast-JAR layout")
    files["sbom.cdx.json"] = encode(inventory(files))
    files[GENERATED] = canonical(files[GENERATED])
    files["SOURCE"] = f"{REPO}/tree/{commit}\n".encode()
    for path in DOCUMENTS:
        files[path] = (ROOT / path).read_bytes()
    files["manifest.json"] = manifest(files)
    output.mkdir(parents=True, exist_ok=True)
    artifact = output / f"ocelle-pulse-quarkus-{match[1]}-{commit[:12]}-linux.zip"
    with ZipFile(artifact, "w") as archive:
        for path, data in sorted(files.items()):
            archive.writestr(ZipInfo(path), data)
    digest = sha(artifact.read_bytes())
    (output / "SHA256SUMS").write_text(f"{digest}  {artifact.name}\n")
    (output / "provenance.json").write_bytes(encode(statement(artifact.name, digest, commit)))
    return artifact, digest


def verify(artifact, digest, commit, extract=None):
    raw = artifact.read_bytes()
    if sha(raw) != digest or not re.fullmatch("[0-9a-f]{40}", commit):
        raise ValueError("Unexpected digest or revision format")
    proof = json.loads(artifact.with_name("provenance.json").read_bytes())
    if proof != statement(artifact.name, digest, commit):
        raise ValueError("Provenance does not match artifact and source")
    with ZipFile(BytesIO(raw)) as archive:
        names = archive.namelist()
        if len(set(names)) != len(names) or any(
                n.startswith("/") or "\\" in n or ".." in Path(n).parts or str(Path(n)) != n for n in names):
            raise ValueError("Invalid archive paths")
        files = {name: archive.read(name) for name in names}
    if files.get("SOURCE") != f"{REPO}/tree/{commit}\n".encode():
        raise ValueError("Wrong source revision")
    expected = files.pop("manifest.json", None)
    if not FIXED | DOCUMENTS | {"sbom.cdx.json"} <= files.keys() or manifest(files) != expected:
        raise ValueError("Incomplete or changed bundle")
    if extract is not None:
        extract.mkdir(mode=0o700, parents=True)
        files["manifest.json"] = expected
        for name, data in files.items():
            dest = extract / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    commands.add_parser("build").add_argument("--output", type=Path, default=ROOT / "build/quarkus-distribution")
    check = commands.add_parser("verify")
    check.add_argument("archive", type=Path)
    check.add_argument("digest")
    check.add_argument("commit")
    check.add_argument("--extract", type=Path)
    args = parser.parse_args()
    try:
        if args.action == "build":
            commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
            artifact, digest = build(args.output, commit)
            print(artifact.name, digest)
        else:
            verify(args.archive, args.digest, args.commit, args.extract)
    except (ValueError, OSError, BadZipFile) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
