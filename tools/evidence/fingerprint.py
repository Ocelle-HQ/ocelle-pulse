# SPDX-License-Identifier: EUPL-1.2
"""Compare the inputs of a manual native or OCI rehearsal in two clean checkouts."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import sys

HARNESSES = {
    "native": ("build.sh", "package.sh", "config/reachability-metadata.json", "verify.sh",
               "rehearse.sh", "guest.sh"),
    "oci": ("rehearse.py", "Dockerfile", "Clientfile", "client.py"),
}
SHARED = ("bundle.py", "office.py", "api.py", "supervision.py", "smoke.py")


def revision(root):
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=root, text=True, stderr=subprocess.PIPE).strip()

    if Path(git("rev-parse", "--show-toplevel")) != root or git("status", "--porcelain"):
        raise ValueError("inconclusive: supply clean checkout roots")
    return git("rev-parse", "HEAD")


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def capture(target, runtime, tooling, archive):
    # Native guest.sh mounts tools/quarkus from the runtime working directory.
    # OCI copies that directory's helpers relative to rehearse.py instead.
    shared = runtime if target == "native" else tooling
    paths = {f"tools/{target}/{name}": tooling for name in HARNESSES[target]}
    paths["tools/evidence/fingerprint.py"] = tooling
    paths.update({f"tools/quarkus/{name}": shared for name in SHARED})
    for helper in ("tools/release/__init__.py", "tools/release/archive_names.py"):
        if (shared / helper).exists():
            paths[helper] = shared
    scripts = {name: digest(root / name) for name, root in paths.items()}
    return {
        "target": target, "runtime": revision(runtime), "tooling": revision(tooling),
        "jvm_sha256": digest(archive), "provenance_sha256": digest(archive.with_name("provenance.json")),
        "files_sha256": scripts,
    }


def compare(record, current):
    if not isinstance(record, dict) or not all(record.get(key) for key in current):
        raise ValueError("inconclusive: missing input identity")
    if record != current:
        raise ValueError("rehearsal inputs changed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=HARNESSES)
    parser.add_argument("archive", type=Path)
    parser.add_argument("sha256")
    parser.add_argument("--check", type=Path)
    args = parser.parse_args()
    runtime = Path.cwd()
    tooling = Path(__file__).resolve().parents[2]
    current = capture(args.target, runtime, tooling, args.archive)
    shared = runtime if args.target == "native" else tooling
    subprocess.run([sys.executable, "-B", shared / "tools/quarkus/bundle.py", "verify",
                    args.archive, args.sha256, current["runtime"]], check=True, stderr=subprocess.PIPE)
    if args.check:
        compare(json.loads(args.check.read_text()), current)
        print("Rehearsal inputs match")
    else:
        print(json.dumps(current, sort_keys=True, indent=2))


if __name__ == "__main__":
    try:
        main()
    except (OSError, subprocess.SubprocessError, json.JSONDecodeError):
        sys.exit("inconclusive: cannot verify rehearsal inputs")
    except ValueError as error:
        sys.exit(str(error))
