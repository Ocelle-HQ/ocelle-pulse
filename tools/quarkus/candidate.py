# SPDX-License-Identifier: EUPL-1.2
"""Verify a release against independent inputs before extraction or promotion."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

import bundle
import stable_version

REVIEWERS = {82768698, 34285209}


def approved(reviews):
    return any(review["state"] == "approved" and review["user"]["id"] in REVIEWERS
               and any(env["name"] == "release" for env in review["environments"])
               for review in reviews)


def check_refs(ref, sha, main, tag):
    stable_version.version(ref)
    if not re.fullmatch("[0-9a-f]{40}", sha) or main != sha or tag != sha:
        raise ValueError("Expected the release tag at the reviewed main commit")


def authorize():
    repo = os.environ["GITHUB_REPOSITORY"]
    run = os.environ["GITHUB_RUN_ID"]
    if repo != "Ocelle-HQ/ocelle-pulse" or os.environ["GITHUB_RUN_ATTEMPT"] != "1":
        raise ValueError("Use a fresh dispatch in the upstream repository")

    def get(path):
        return json.loads(subprocess.check_output(["gh", "api", f"repos/{repo}/{path}"]))

    ref = os.environ["GITHUB_REF"]
    version = stable_version.version(ref)
    check_refs(ref, os.environ["GITHUB_SHA"], get("commits/heads/main")["sha"],
               get("commits/tags/v" + version)["sha"])
    if not approved(get(f"actions/runs/{run}/approvals")):
        raise ValueError("Missing release environment approval")
    return version


def check_versions(names, rows, version):
    apps = [name for name in names if name.startswith("app/")]
    expected = [f"dev.ocelle.pulse:{name}::jar:{version}"
                for name in ("pulse-domain", "pulse-local", "pulse-sqlite")]
    pulse = sorted(row for row in rows if row.startswith("dev.ocelle.pulse:"))
    if apps != [f"app/pulse-quarkus-{version}.jar"] or pulse != expected:
        raise ValueError("Unexpected application or module version")


def verify(directory, digest, commit, version=stable_version.DEFAULT, extract=None):
    if not re.fullmatch("[0-9a-f]{64}", digest):
        raise ValueError("Expected a SHA-256 digest")
    artifact = directory / f"ocelle-pulse-quarkus-{version}-{commit[:12]}-linux.zip"
    if (directory / "SHA256SUMS").read_bytes() != f"{digest}  {artifact.name}\n".encode():
        raise ValueError("Release checksum or filename mismatch")
    bundle.verify(artifact, digest, commit)
    with ZipFile(artifact) as archive:
        check_versions(archive.namelist(), archive.read(bundle.DEPENDENCIES).decode().splitlines(), version)
    if extract is not None:
        bundle.verify(artifact, digest, commit, extract)
    return artifact


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("digest")
    parser.add_argument("commit")
    parser.add_argument("--extract", type=Path)
    parser.add_argument("--previous", action="store_true")
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--authorize", action="store_true")
    source.add_argument("--tag", default="v" + stable_version.DEFAULT)
    args = parser.parse_args()
    version = authorize() if args.authorize else stable_version.version("refs/tags/" + args.tag)
    if args.authorize:
        names = {path.name for path in args.directory.iterdir()}
        expected = {"SHA256SUMS", "provenance.json",
                    f"ocelle-pulse-quarkus-{version}-{args.commit[:12]}-linux.zip"}
        if names != expected and names != expected | {"attestation.json"}:
            parser.error("Unexpected release assets")
        if args.previous or args.commit != os.environ["GITHUB_SHA"]:
            parser.error("Cannot promote a rehearsal or different commit")
    print(verify(args.directory, args.digest, args.commit,
                 version + "-rc.1" if args.previous else version, args.extract))
