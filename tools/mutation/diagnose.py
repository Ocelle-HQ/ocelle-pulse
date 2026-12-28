# SPDX-License-Identifier: EUPL-1.2
"""Compare a weakened control with the real expiry test using one PIT mutation."""
import argparse
import csv
import hashlib
import os
import re
import signal
import subprocess
from contextlib import suppress
from functools import partial
from pathlib import Path
from tempfile import TemporaryDirectory
from time import monotonic

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "pulse-domain/src"
PACKAGE = "dev.ocelle.pulse.domain"
DOMAIN = SRC / "main/java/dev/ocelle/pulse/domain"
SESSIONS = DOMAIN / "Sessions.java"
TEST = SRC / "test/java/dev/ocelle/pulse/domain/SessionTest.java"
INPUTS = ["pulse-domain", "tools/mutation", "build.gradle", "settings.gradle", "gradle", "gradlew"]
PIT = "1.31.1"
PLUGIN = "1.2.3"
JARS = [
    ("org/pitest", "pitest", PIT, "7e9f8c486456a752013840bf857803a01c57661645cb0db2270fd082d57ee7a5"),
    ("org/pitest", "pitest-entry", PIT, "11e9685150ec822a240ac5cba80f9b673f1a29dc2d635f3689e52e50ca3e29bd"),
    ("org/pitest", "pitest-command-line", PIT, "ea581fb9fd9c617a901dac18af9718c7f4c86845b17312141af5c3989276359c"),
    ("org/pitest", "pitest-junit5-plugin", PLUGIN, "d3e2fcc8db5fd52c0c4ac2fe0d937e64da3df39b657093a1581b5fd463f9be64"),
    ("org/apache/commons", "commons-text", "1.14.0", "121fce2282910c8f0c3ba793a5436b31beb710423cbe2d574a3fb7a73c508e92"),
    ("org/apache/commons", "commons-lang3", "3.18.0", "4eeeae8d20c078abb64b015ec158add383ac581571cddc45c68f0c9ae0230720"),
]


class Missing(Exception):
    """The trial cannot establish a result."""


def command(deadline, *args, cwd=ROOT):
    if monotonic() >= deadline:
        raise Missing("time limit reached")
    with subprocess.Popen(args, cwd=cwd, start_new_session=True, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL, text=True) as process:
        try:
            stdout, _ = process.communicate(timeout=deadline - monotonic())
        except (subprocess.TimeoutExpired, KeyboardInterrupt):
            with suppress(ProcessLookupError):
                os.killpg(process.pid, signal.SIGKILL)
            raise Missing("process group interrupted or time limit reached") from None
        if process.returncode:
            raise Missing(f"{args[0]} exited {process.returncode}")
        return stdout.strip()


def changed(base, run):
    revision = run("git", "rev-parse", "--verify", "--end-of-options", base + "^{commit}")
    tracked = run("git", "diff", "--name-only", revision, "--", *INPUTS)
    untracked = run("git", "ls-files", "--others", "--exclude-standard", "--", *INPUTS)
    return bool(tracked or untracked)


def verify(content, expected):
    if hashlib.sha256(content).hexdigest() != expected:
        raise Missing("artifact checksum mismatch")


def classpath(work, run):
    output = work / "classpath"
    run("./gradlew", "--no-daemon", "-I", "tools/mutation/classpath.gradle",
        f"-PexpiryOutput={output}", ":pulse-domain:expiryClasspath")
    jars = []
    for group, artifact, version, digest in JARS:
        name = f"{artifact}-{version}.jar"
        url = f"https://repo.maven.apache.org/maven2/{group}/{artifact}/{version}/{name}"
        jar = work / name
        run("curl", "-q", "--fail", "--silent", "--max-time", "20", "--output", jar, url)
        verify(jar.read_bytes(), digest)
        jars.append(str(jar))
    return os.pathsep.join([*jars, output.read_text(), str(work / "main")])


def decision_line(source):
    guard = "if (reading == null || now.compareTo(reading.deadline()) >= 0) {"
    lines = [i for i, line in enumerate(source.splitlines(), 1) if line.strip() == guard]
    if len(lines) != 1:
        raise Missing("expiry guard changed")
    return lines[0]


def isolate(source):
    signature = "    @Test\n    void expiryIsExclusive() {"
    if source.count(signature) != 1:
        raise Missing("expiry test changed")
    # Keep helpers and the original method body. Disable other tests in this copy only.
    return re.sub(r"^    (?:@Property.*|@Test(?!\n    void expiryIsExclusive\(\)))\n",
                  "", source, flags=re.MULTILINE)


def weaken(reference):
    start = reference.index("    void expiryIsExclusive() {")
    end = reference.index("\n    }", start)
    body = reference[start:end]
    for assertion in (
        "assertFalse(sessions.snapshot(FIRST, LIMIT).available());",
        "assertEquals(Liveness.UNKNOWN, sessions.snapshot(FIRST, LIMIT).liveness());",
        "assertEquals(0, sessions.availableCount(PROJECT, LIMIT));",
    ):
        line = "\n        " + assertion
        if body.count(line) != 1:
            raise Missing("equality checks changed")
        body = body.replace(line, "")
    return reference[:start] + body + reference[end:]


def outcome(report, line):
    rows = list(csv.reader(report.splitlines(), strict=True))
    expected = ["Sessions.java", PACKAGE + ".Sessions",
                "org.pitest.mutationtest.engine.gregor.mutators.ConditionalsBoundaryMutator",
                "consensus", str(line)]
    if len(rows) != 1 or rows[0][:5] != expected:
        raise Missing("expected exactly one mutation at the expiry guard")
    killer = (f"{PACKAGE}.SessionTest.[engine:junit-jupiter]/"
              f"[class:{PACKAGE}.SessionTest]/[method:expiryIsExclusive()]")
    if rows[0][5:] not in (["KILLED", killer], ["SURVIVED", "none"]):
        raise Missing("inconclusive mutation or unexpected killing test")
    return rows[0][5]


def trial(work, run, cp, line, name, source):
    directory = work / name
    directory.mkdir()
    test = directory / "SessionTest.java"
    test.write_text(source)
    run("javac", "-g", "-cp", cp, "-d", directory, test)
    start = monotonic()
    run("java", "-cp", cp + os.pathsep + str(directory),
        "org.pitest.mutationtest.commandline.MutationCoverageReport",
        "--targetClasses", PACKAGE + ".Sessions", "--targetTests", PACKAGE + ".SessionTest",
        "--sourceDirs", SRC / "main/java", "--reportDir", directory / "report",
        "--outputFormats", "CSV", "--threads", "1", "--mutators", "CONDITIONALS_BOUNDARY",
        "--excludedMethods", "observe,*checkpoint*", cwd=directory)
    result = outcome((directory / "report/mutations.csv").read_text(), line)
    print(f"{name} {result} in {monotonic() - start:.3f}s")
    return result


def diagnose(work, run):
    version = run("java", "--version")
    if not re.match(r"(openjdk|java) 25[. +]", version) or not run("javac", "--version").startswith("javac 25"):
        raise Missing("JDK 25 required")
    print(f"{version.splitlines()[0]} | PIT {PIT} | JUnit 5 plugin {PLUGIN}")
    line = decision_line(SESSIONS.read_text())
    reference = isolate(TEST.read_text())
    control = weaken(reference)
    print(f"Sessions.consensus line {line} | >= to > | SessionTest.expiryIsExclusive")
    cp = classpath(work, run)
    run("javac", "-g", "-d", work / "main", *sorted(DOMAIN.glob("*.java")))
    weak = trial(work, run, cp, line, "control", control)
    intact = trial(work, run, cp, line, "reference", reference)
    if (weak, intact) != ("SURVIVED", "KILLED"):
        raise Missing("expected a survivor only in the weakened control")
    print("Expiry test detected the inclusive-deadline mutant.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", help="skip when diagnostic inputs match this revision")
    args = parser.parse_args()
    start = monotonic()
    run = partial(command, start + 180)
    try:
        if os.name != "posix":
            raise Missing("requires POSIX process groups")
        head = run("git", "rev-parse", "HEAD")
        dirty = changed(head, run)
        print(f"Revision {head}" + (" + local input changes" if dirty else ""))
        if args.base and not changed(args.base, run):
            print("SKIPPED unchanged inputs")
            return 0
        with TemporaryDirectory() as work:
            diagnose(Path(work), run)
        return 0
    except (Missing, OSError, ValueError, csv.Error) as error:
        print("MISSING EVIDENCE:", error if isinstance(error, Missing) else type(error).__name__)
        return 1
    finally:
        print(f"Elapsed {monotonic() - start:.3f}s")


if __name__ == "__main__":
    raise SystemExit(main())
