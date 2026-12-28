#!/usr/bin/env bash
# SPDX-License-Identifier: EUPL-1.2
# Called by build.sh after pinning the JVM inventory and native toolchain.
set -euo pipefail
umask 077
here=$(cd "$(dirname "$0")" && pwd)
jvm=$1
revision=$2
out=build/native-linux-x64
bin=pulse-quarkus/build
mkdir -p build
mkdir "$out" || { echo 'Use a fresh output directory.' >&2; exit 1; }
install -m 700 "$bin"/pulse-quarkus-*-runner "$out/pulse"
sqlite=libsqlitejdbc.so
[[ -s $bin/$sqlite ]] || { echo 'Missing exported SQLite JNI library.' >&2; exit 1; }
unzip -p "$jvm"/lib/main/org.xerial.sqlite-jdbc-*.jar "org/sqlite/native/Linux/x86_64/$sqlite" |
  cmp - "$bin/$sqlite"
install -m 600 "$bin/$sqlite" "$out/"
cp -r "$jvm"/{LICENSE,LICENSES,SOURCE,sbom.cdx.json,notices,quarkus-app-dependencies.txt} "$out/"
mkdir "$out/graal"
cp -r "$GRAALVM_HOME"/{LICENSE.txt,LICENSE_NATIVEIMAGE.txt,THIRD_PARTY_LICENSE.txt,legal} "$out/graal/"
cp "$here"/config/reachability-metadata.json "$out/"
{
  printf 'revision %s\njvm-zip-sha256 %s\ngraalvm-archive-sha256 %s\n' "$revision" "$3" "$4"
  "$GRAALVM_HOME/bin/native-image" --version
  gcc -dumpfullversion
  getconf GNU_LIBC_VERSION
  (cd "$here" && sha256sum build.sh package.sh config/reachability-metadata.json)
  (cd "$out" && readelf -d pulse "$sqlite" | grep -E '^File:|NEEDED')
} > "$out/inputs.txt"
(
  cd "$out"
  find . -type f ! -path ./SHA256SUMS -print0 | LC_ALL=C sort -z | xargs -0 sha256sum > SHA256SUMS
  sha256sum SHA256SUMS
  stat -c '%n %s bytes' pulse "$sqlite"
)
