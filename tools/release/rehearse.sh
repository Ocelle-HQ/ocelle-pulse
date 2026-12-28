#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
set -euo pipefail
cd "$(dirname "$0")/../.."
if [[ -n $(git status --porcelain --untracked-files=normal) ]]; then
  echo 'Use a clean checkout for revision-bound evidence.' >&2
  exit 1
fi
saved=$(mktemp -d)
trap 'rm -rf "$saved"' EXIT
./gradlew clean assure :pulse-local:stageRuntime --no-build-cache
python3 -B tools/release/bundle.py
cp build/distribution/{SHA256SUMS,provenance.json} "$saved"
./gradlew clean :pulse-local:stageRuntime --offline --no-build-cache
python3 -B tools/release/bundle.py
cmp "$saved/SHA256SUMS" build/distribution/SHA256SUMS
cmp "$saved/provenance.json" build/distribution/provenance.json
python3 -B tools/release/smoke.py
