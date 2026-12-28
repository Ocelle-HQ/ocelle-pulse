#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
# Run only inside the private network namespace created by rehearse.sh.
set -euo pipefail
python=$(/usr/bin/python3 -BS -c 'import sysconfig; print(sysconfig.get_path("stdlib"))')
guest=(bwrap --die-with-parent --unshare-pid --clearenv --setenv PATH /usr/bin
  --ro-bind /usr/bin/python3 /usr/bin/python3 --ro-bind "$python" "$python"
  --proc /proc --dev /dev --tmpfs /tmp --ro-bind tools/quarkus /client
  --ro-bind "$1/pulse" /host/pulse)
for lib in /lib64/ld-linux-x86-64.so.2 /lib/x86_64-linux-gnu/lib{c.so.6,m.so.6,z.so.1,pthread.so.0,dl.so.2,rt.so.1,gcc_s.so.1,expat.so.1,ssl.so.3,crypto.so.3,bz2.so.1.0,lzma.so.5}; do
  guest+=(--ro-bind "$lib" "$lib")
done
"${guest[@]}" /usr/bin/python3 -BS - <<'PY'
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile

if shutil.which("java") or set(name for _, name in socket.if_nameindex()) != {"lo"}:
    raise SystemExit("Expected loopback only and no Java")
with tempfile.TemporaryDirectory() as home:
    data = Path(home, "data")
    data.mkdir(mode=0o700)
    env = dict(PATH=os.environ["PATH"], PULSE_API="true", PULSE_PROJECT="a" * 32,
               PULSE_STORE="sqlite", PULSE_RUN_DIR=home + "/run", PULSE_DATA_DIR=str(data))
    proc = subprocess.run(["/host/pulse", "-Dorg.sqlite.lib.path=/host"], cwd=home, env=env,
                          timeout=15, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if (proc.returncode == 0 or b"Cannot start Pulse host" not in proc.stdout
            or b"Pulse supervised ready" in proc.stdout or Path(home, "run").exists()):
        raise SystemExit("Missing SQLite did not fail cleanly")
    print("No Java, loopback only. Refused unavailable SQLite.")
PY
exec "${guest[@]}" --ro-bind "$1/libsqlitejdbc.so" /host/libsqlitejdbc.so \
  /usr/bin/python3 -BS /client/office.py --seconds "$2" /host/pulse -Dorg.sqlite.lib.path=/host
