#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
# The digest of SHA256SUMS and full commit must come from a trusted source.
set -euo pipefail
[[ $# == 3 && $2 =~ ^[0-9a-f]{64}$ && $3 =~ ^[0-9a-f]{40}$ ]] ||
  { echo 'Supply directory, trusted manifest digest and full revision.' >&2; exit 1; }
cd "$1"
[[ -f SHA256SUMS && $(sha256sum < SHA256SUMS) == "$2  -" ]] ||
  { echo 'Untrusted native manifest.' >&2; exit 1; }
[[ -x pulse && -f pulse && ! -L pulse ]] ||
  { echo 'Missing native executable.' >&2; exit 1; }
[[ -s libsqlitejdbc.so && ! -L libsqlitejdbc.so ]] ||
  { echo 'Missing SQLite JNI library.' >&2; exit 1; }
sha256sum --quiet --strict -c SHA256SUMS
[[ $(cat SOURCE) == "https://github.com/Ocelle-HQ/ocelle-pulse/tree/$3" ]] ||
  { echo 'Unexpected native revision.' >&2; exit 1; }
