# Run Pulse for one local session

Use the unpacked distribution on a trusted Linux machine with JDK 25. Start in the distribution root. Pick a fresh directory under a private parent you control. Keep the absolute path short enough for a Linux Unix socket, including the final `/claude.sock`.

```sh
parent=$(mktemp -d)
run_dir="$parent/pulse"
printf 'Runtime directory %s\n' "$run_dir"
java -cp 'lib/*' dev.ocelle.pulse.launch.Pulse --run-dir "$run_dir" --seconds 300
```

The foreground process serves one new in-memory project. It starts with an empty snapshot and no producer. Existing directories are refused. The service lifetime defaults to 900 seconds and accepts whole seconds from 1 through 900. Read access expires at the launch deadline. Restarting creates a new project, generation and credential.

## Read the snapshot

Set `run_dir` in a second shell to the printed directory. Pulse creates that directory with mode 0700 and exclusively creates `connection.properties` with mode 0600. Wait for the complete two-line file before reading. Keep it private. The `uri` points to a loopback port and `token` is a bearer secret for this launch. Keep the token out of command arguments, browser contexts, logs and URLs.

This optional Python 3 example reads directly over loopback without a proxy or redirect. It prints only the number of sessions.

```sh
python3 -IB - "$run_dir" <<'PY'
import http.client, json, pathlib, sys, urllib.parse
file = pathlib.Path(sys.argv[1]) / "connection.properties"
settings = dict(row.split("=", 1) for row in file.read_text("ascii").splitlines())
uri = urllib.parse.urlsplit(settings["uri"])
if uri.scheme != "http" or uri.hostname != "127.0.0.1" or not uri.port or uri.path != "/v2/presence":
    raise SystemExit("Unexpected endpoint")
client = http.client.HTTPConnection("127.0.0.1", uri.port, timeout=3)
client.request("GET", uri.path, headers={"Authorization": "Bearer " + settings["token"]})
response = client.getresponse()
if response.status != 200:
    raise SystemExit(response.status)
print(len(json.load(response)["sessions"]))
client.close()
PY
```

## Observe one Claude Code launch

Add `--claude` to the Java command before starting Pulse. This enables a mode 0600 Unix stream socket inside the private directory. The receiver checks the peer's OS user against the directory owner. Every process under that account must be trusted. Reserve the socket for a single trusted project and runtime launch.

Use Python 3.10+ and Claude Code 2.1.358 from the second shell. This optional invocation can contact your configured model and incur charges.

```sh
overlay=$(python3 -IB tools/claude/claude_hook.py --settings)
PULSE_HOOK_SOCKET="$run_dir/claude.sock" claude --settings "$overlay" -p 'Respond with OK'
```

The hook forwards an allowlisted event and a pseudonymous handle. Pulse receives no prompts or transcript contents. One worker reads one newline-terminated record per connection, up to 98 bytes with a 250 ms deadline. It stamps deliveries in receipt order. The first 1,024 nonempty framed deliveries consume the launch budget, including invalid records. Later deliveries are ignored. Dropped events can leave presence unknown. Liveness evidence lasts 30 seconds. The store uses a one-minute replay window. Terminal session state remains in memory until shutdown.

## Stop and remove

Omit the overlay and socket variable on subsequent Claude invocations. No persistent hook settings are changed. Press Ctrl+C, send SIGTERM or let the deadline pass. Normal shutdown closes the listeners, discards in-memory state and removes the original handoff and socket, then the directory if empty. Remove the empty parent with `rmdir "$parent"`. After a forced kill, confirm the process has exited before removing any stale handoff and socket you own. Never reuse a previous launch's credential.
