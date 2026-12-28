# SPDX-License-Identifier: EUPL-1.2
"""Exercise two verified JVM bundles on disposable, private SQLite data."""
import argparse
from contextlib import closing
from pathlib import Path
import re
import sqlite3
import tempfile
import time
from uuid import uuid4

from api import request, require
from office import PATH, exercise, launch, snapshot


def version(jar):
    require(jar.is_absolute() and jar.name == "quarkus-run.jar" and jar.is_file(),
            "Supply an absolute path to the extracted quarkus-run.jar")
    apps = list((jar.parent / "app").glob("*.jar"))
    require(len(apps) == 1, "Expected one application JAR")
    match = re.fullmatch(r"pulse-quarkus-(\d+\.\d+\.\d+(?:-rc\.\d+)?)\.jar", apps[0].name)
    require(match, "Unexpected application version")
    return match[1]


def copy_database(source, target, restore=False):
    require(source.is_file() and not target.exists(), "Expected an existing source and a fresh destination")
    with closing(sqlite3.connect(source.as_uri() + "?mode=ro", uri=True)) as src, \
            closing(sqlite3.connect(target)) as dst:
        src.backup(dst)
        require(dst.execute("PRAGMA integrity_check").fetchall() == [("ok",)], "Bad SQLite backup")
        if restore:
            with dst:
                change = dst.execute("UPDATE pulse SET generation=? WHERE id=1", (str(uuid4()),))
                require(change.rowcount == 1, "Cannot renew restored generation")


def verify_state(port, grant, before):
    state = snapshot(port, grant)
    require(state["revision"] == before["revision"] and len(state["sessions"]) == 10
            and sum(s["activity"] == "busy" for s in state["sessions"]) == 6,
            "Expected the original ten sessions and revision")
    request(port, PATH + "/events", 409, grant, headers=[("Last-Event-ID", before["cursor"])])


def drill(previous, current, home):
    data = home / "data"
    data.mkdir(mode=0o700)
    db = data / "presence.db"
    backup = home / "backup.db"
    with launch(previous, home, True) as (proc, port, _, old):
        def send(frame):
            proc.stdin.write(frame)
            proc.stdin.flush()

        before = exercise(port, old, send)
        proc.stdin.close()
    copy_database(db, backup)

    with launch(current, home, True) as (proc, port, _, upgraded):
        request(port, PATH, 401, old)
        verify_state(port, upgraded, before)
        proc.stdin.write(f"SessionStart\t{11:032x}\n".encode())
        proc.stdin.close()
        deadline = time.monotonic() + 10
        while len(snapshot(port, upgraded)["sessions"]) != 11:
            require(time.monotonic() < deadline, "Upgrade did not persist the extra session")
            time.sleep(.05)

    data.rename(home / "upgraded")
    data.mkdir(mode=0o700)
    copy_database(backup, db, restore=True)
    with launch(previous, home, False) as (_, port, _, restored):
        request(port, PATH, 401, upgraded)
        request(port, PATH, 401, old)
        verify_state(port, restored, before)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("previous", type=Path)
    parser.add_argument("current", type=Path)
    args = parser.parse_args()
    rc, stable = version(args.previous), version(args.current)
    require(rc == stable + "-rc.1", "Expected a release candidate followed by its stable version")
    java = ["java", "--enable-native-access=ALL-UNNAMED", "-jar"]
    with tempfile.TemporaryDirectory() as tmp:
        drill([*java, args.previous], [*java, args.current], Path(tmp))
    print(f"Verified SQLite upgrade and rollback {rc} -> {stable} -> {rc} (10 -> 11 -> 10 sessions)")
