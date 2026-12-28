#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
set -euo pipefail

check() {
  python3 -B tools/quarkus/candidate.py "$1" "$DIGEST" "$GITHUB_SHA" --authorize
}
verify_signature() {
  gh attestation verify "$1/$name" --repo "$GITHUB_REPOSITORY" \
    --signer-workflow "$GITHUB_REPOSITORY/.github/workflows/release.yml" \
    --source-ref "$GITHUB_REF" --source-digest "$GITHUB_SHA" --bundle "$1/attestation.json"
}
archive=$(check candidate)
name=${archive##*/}
cp "$BUNDLE" candidate/attestation.json
verify_signature candidate
assets=("$name" SHA256SUMS provenance.json attestation.json)
tag=${GITHUB_REF#refs/tags/}
existing=$(gh api --paginate "repos/$GITHUB_REPOSITORY/releases" \
  --jq ".[] | select(.tag_name == \"$tag\") | .id")
if [[ -n "$existing" ]]; then
  echo 'Release or draft already exists. Inspect it manually.' >&2
  exit 1
fi
gh release create "$tag" --verify-tag --draft --title "Ocelle Pulse $tag" \
  --notes "Linux x64 with Java 25. [Installation and verification]($GITHUB_SERVER_URL/$GITHUB_REPOSITORY/blob/$GITHUB_SHA/docs/release.md). SHA-256 $DIGEST." \
  "${assets[@]/#/candidate/}"
gh release download "$tag" --dir staged
diff -qr candidate staged
check staged
gh release edit "$tag" --draft=false
public=$(gh api "repos/$GITHUB_REPOSITORY/releases/tags/$tag" --jq '.draft == false and .prerelease == false')
test "$public" = true
gh release download "$tag" --dir published
diff -qr candidate published
check published
verify_signature published
