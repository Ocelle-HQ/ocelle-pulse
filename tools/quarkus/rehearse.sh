#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
# Offline, opt-in and limited to the caller's machine. No tag or publication.
set -euo pipefail
cd "$(dirname "$0")/../.."
umask 077
revision=$(git rev-parse HEAD)
clean() {
  [[ -z $(git status --porcelain --untracked-files=normal) && $(git rev-parse HEAD) == "$revision" ]] ||
    { echo "Use a clean checkout at one revision." >&2; exit 1; }
}
clean
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
out=build/quarkus-distribution
build() {
  ./gradlew --offline clean :pulse-quarkus:quarkusBuild :pulse-local:stageRuntime --no-build-cache --max-workers=2
  clean
  python3 -B tools/quarkus/bundle.py build
}
python3 -B -m unittest discover -s tools/quarkus -p test_bundle.py
build
cp "$out"/{SHA256SUMS,provenance.json} "$tmp"
build
cmp "$tmp/SHA256SUMS" "$out/SHA256SUMS"
cmp "$tmp/provenance.json" "$out/provenance.json"
read -r digest name < "$tmp/SHA256SUMS"
archive="$out/$name"
sha256sum "$archive"
verify() { python3 -B tools/quarkus/bundle.py verify "$@"; }
verify "$archive" "$digest" "$revision" --extract "$tmp/host"
cp "$archive" "$tmp/$name"
printf x >> "$tmp/$name"
if verify "$tmp/$name" "$digest" "$revision" || verify "$archive" "$digest" "$(printf '%040d' 0)"; then
  echo 'A negative control was accepted.' >&2
  exit 1
fi
python3 -B tools/release/bundle.py
timeout 19m unshare --user --map-root-user --net bash -ec '
  ip link set lo up
  python3 -B tools/quarkus/office.py --seconds "$2" java --enable-native-access=ALL-UNNAMED -jar "$1"
  python3 -B tools/release/smoke.py
' bash "$tmp/host/quarkus-run.jar" "${1:-915}"
clean
printf 'Verified %s in %ss\n' "$revision" "$SECONDS"
