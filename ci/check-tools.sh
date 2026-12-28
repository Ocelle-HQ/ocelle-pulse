#!/usr/bin/env bash
set -euo pipefail
bin=$(mktemp -d)
trap 'rm -rf "$bin"' EXIT
fetch() {
  curl -fsSL --retry 2 --max-time 90 "$1" -o "$bin/tool.tgz"
  echo "$2  $bin/tool.tgz" | sha256sum --check
  tar xzf "$bin/tool.tgz" -C "$bin" "$3"
}
fetch https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_linux_amd64.tar.gz 8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8 actionlint
"$bin/actionlint"
fetch https://github.com/oasdiff/oasdiff/releases/download/v1.46.0/oasdiff_1.46.0_linux_amd64.tar.gz f426537c8798109d096d2b72e63b02bfcc1de03f3b732c215032b872f76b39c9 oasdiff
for spec in contracts/openapi/{v1,v2}/presence.yaml; do
  "$bin/oasdiff" validate "$spec"
  if [[ -n "${BASE_SHA:-}" ]]; then
    git cat-file -e "$BASE_SHA^{commit}"
    if git cat-file -e "$BASE_SHA:$spec" 2>/dev/null; then
      git show "$BASE_SHA:$spec" > "$bin/base.yaml"
      "$bin/oasdiff" breaking "$bin/base.yaml" "$spec" --fail-on ERR
    fi
  fi
done
