#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
set -euo pipefail
umask 077
here=$(cd "$(dirname "$0")" && pwd)
"$here/verify.sh" "$1" "$2" "$3"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -r "$1" "$tmp/broken"
refuse() {
  if "$here/verify.sh" "$tmp/broken" "$1" "$2"; then
    echo 'Broken candidate was accepted.' >&2
    exit 1
  fi
}
refuse "$2" "$(printf '%040d' 0)"
refuse "$(printf '%064d' 0)" "$3"
printf x >> "$tmp/broken/pulse"
refuse "$2" "$3"
cp "$1/pulse" "$tmp/broken/"
mv "$tmp/broken/libsqlitejdbc.so" "$tmp/"
refuse "$2" "$3"
timeout -k 10s 18m unshare -Urn bash -ec 'ip link set lo up; exec "$@"' bash "$here/guest.sh" "$1" "${4:-70}"
