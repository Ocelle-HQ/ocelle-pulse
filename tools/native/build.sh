#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
# Run in a clean Pulse checkout with a verified same-revision JVM distribution.
set -euo pipefail
umask 077
here=$(cd "$(dirname "$0")" && pwd)
[[ $(uname -sm) == 'Linux x86_64' && $# == 3 ]] ||
  { echo 'Linux x64 only. Supply GraalVM tar.gz, JVM ZIP and trusted ZIP SHA-256.' >&2; exit 1; }
revision=$(git rev-parse HEAD)
clean() {
  [[ -z $(git status --porcelain) && $(git rev-parse HEAD) == "$revision" ]] ||
    { echo "Use a clean checkout at one revision." >&2; exit 1; }
}
clean
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 -B tools/quarkus/bundle.py verify "$2" "$3" "$revision" --extract "$tmp/jvm"
graal=d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0
[[ $(sha256sum < "$1") == "$graal  -" ]] || { echo 'Unexpected GraalVM archive' >&2; exit 1; }
export GRAALVM_HOME="$tmp/graal"
mkdir "$GRAALVM_HOME"
tar xzf "$1" --strip-components=1 -C "$GRAALVM_HOME"
"$GRAALVM_HOME/bin/native-image" --version
build=$PWD/pulse-quarkus/build
# Keep the JDBC provider and its JNI feature reachable. Export the exact shared
# object so a supervisor can verify it without relying on temp-file extraction.
timeout -k 30s 25m ./gradlew --no-daemon --offline --no-build-cache --max-workers=2 \
  :pulse-quarkus:clean :pulse-quarkus:quarkusBuild \
  -Dquarkus.native.enabled=true -Dquarkus.package.jar.enabled=false \
  -Dquarkus.native.native-image-xmx=7g \
  "-Dquarkus.native.additional-build-args=--parallelism=2,-J-XX:ActiveProcessorCount=2,-march=compatibility,-H:ConfigurationFileDirectories=$here/config,-Dorg.sqlite.lib.exportPath=$build"
clean
"$here/package.sh" "$tmp/jvm" "$revision" "$3" "$graal"
printf 'Native build and packaging completed in %ss\n' "$SECONDS"
