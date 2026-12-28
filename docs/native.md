# Rehearse Pulse without Java on Linux x64

Studio integrators can test a native host with the [JVM rehearsal](quarkus-bundle.md)
as the reference and fallback. The host needs a matching SQLite JNI library
beside the executable. No release, upload or Studio installation is involved.

The tested target is Debian 13 x86-64 with glibc 2.41. The executable
links to the glibc loader, `libc.so.6` and `libz.so.1`. Its JNI library
also needs `libm.so.6` and `libpthread.so.0`. There is no system SQLite
installation requirement. Other distributions, architectures, musl,
Windows and macOS remain untested.

## Build locally

Use a clean checkout in a private directory on Debian 13 x86-64, a JDK 25
Gradle environment, GCC, glibc development files, zlib development files,
binutils, Bash, GNU coreutils, tar, gzip, unzip and Python 3. Prime Gradle
and complete the JVM rehearsal first. Keep its verified ZIP and adjacent
provenance for the same commit.

Download the [GraalVM Community 25.6.5.1 Linux x64 archive](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-x64_bin.tar.gz)
separately. The build checks SHA-256
`d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0`
before extraction. Supply the trusted JVM digest from the original build.

Before building, [record the rehearsal inputs](../tools/evidence/README.md)
with `target=native`, `ARCHIVE="$JVM_ZIP"` and `SHA256="$JVM_SHA256"`.
Check them again after the guest exits and retain the run summary.

```sh
timeout 30m tools/native/build.sh "$GRAAL_ARCHIVE" "$JVM_ZIP" "$JVM_SHA256"
```

This manual Gradle invocation uses offline resolution, two workers, two
native compiler threads, a 7 GiB compiler heap and a 25-minute compile
limit. Normal pull request jobs build the JVM only. Use a fresh output
directory for each run. Keep the log, full Git revision and the printed
SHA-256 of `SHA256SUMS` separately from `build/native-linux-x64`.

The directory contains the host, JNI library, source attribution, GraalVM
notices, Pulse licence, Maven inventory and notices from the same verified
JVM archive. The SBOM lists build inputs to native compilation. Reachability
analysis may remove code. See `inputs.txt` for toolchain, input digests
and direct ELF dependencies. Review those licences and transitive system
dependencies before considering distribution. Checksums are unsigned.

## Rehearse offline

Install bubblewrap, util-linux and iproute2 on the test machine. This
requires unprivileged user, mount, PID and network namespaces. Run in the
same source revision with a private copy of the output. Supply the trusted
manifest digest and full revision from the build record.

```sh
out=$PWD/build/native-linux-x64
tools/native/verify.sh "$out" "$MANIFEST_SHA256" "$REVISION"
tools/native/rehearse.sh "$out" "$MANIFEST_SHA256" "$REVISION" 70
```

Verification rejects an incorrect revision or manifest digest, a damaged
copy of the executable and a missing SQLite library. Expected failures
print diagnostics before startup. A guest without the SQLite library
must fail before issuing a grant. The positive run mounts only the two
runtime files, selected system libraries, Python and the shared client,
with private temporary storage, a fresh process namespace and loopback.
It does not mount a JDK or JRE. Pass `915` for the longer soak.

Quarkus disables automatic service loading. The native metadata registers
the JDBC provider descriptor and SQLite driver constructor. Xerial exports
the Linux x64 library during compilation and the build compares its bytes
to the verified JDBC JAR. Use a trusted, immutable directory. After
verification, a supervisor uses `"$out/pulse" "-Dorg.sqlite.lib.path=$out"`
with the same private environment and pipes as the JVM host. Stop if
verification or loading fails. Never change storage mode to recover.

To roll back, stop the native process, confirm its handoff is gone, then
start a separately verified same-revision JVM host with fresh private
runtime and data directories. Keep the original data untouched. The
[preview launcher](distribution.md) remains available for its bounded
in-memory use case. No cross-version database migration is tested.

## Local evidence for #44

[PR #58](https://github.com/Ocelle-HQ/ocelle-pulse/pull/58) records this
comparison. The retained manifest matches the digest below. Its inputs.txt
fingerprints for build.sh, package.sh and config/reachability-metadata.json
match the [files at 24e57a9](https://github.com/Ocelle-HQ/ocelle-pulse/tree/24e57a947acdc3824682b878c85a6c46d6db21c3/tools/native).
The exact external tooling revision and full rehearsal script fingerprints
were not retained. The three matches establish file equality only.
See also the [separate container run](oci.md#local-evidence-for-45).

Both candidates used Pulse [13ab652](https://github.com/Ocelle-HQ/ocelle-pulse/tree/13ab652a71ceb140e37b75e7ca9ae99378e4f1c3).
For the comparison, the native scripts ran from outside that clean
checkout against its verified JVM archive. GCC 14.2.0 and GraalVM CE
25.6.5.1 produced the compatibility-targeted executable. The native
build and packaging took 603 seconds on two logical CPUs, with a compiler
peak RSS of 2.51 GiB. GraalVM reported six deprecation warnings about
fallback, URL protocols and proxy configuration. Recheck them when
upgrading. This manual run used zero GitHub Actions minutes.

| Observation | JVM | Native |
| --- | ---: | ---: |
| Runtime files in bytes | 34,547,180 | 44,648,832 |
| First authenticated read | 1.580 s | 0.096 s |
| Peak RSS before first stop | 133,772 KiB | 56,492 KiB |
| First authenticated read after restart | 2.134 s | 0.049 s |
| Peak RSS after restart | 130,668 KiB | 41,764 KiB |

The JVM runtime count includes the application, libraries, Quarkus files
and runner, excluding the JDK. Its ZIP was 35,485,407 bytes. Native
counts include the 43,518,272-byte executable and 1,130,560-byte JNI
library. Both counts exclude documentation and the system libraries.
These are single observations on a shared host. The client measured
elapsed time to a successful read and sampled Linux `VmHWM` before each
shutdown. Results are workload observations, with no performance guarantee.

The isolated native run completed in 72.5 seconds, including the 70-second
renewal scenario. Both runs passed the shared ten-session workload
(6 → 10 → 6 busy), authenticated routes, SSE reconnect, SQLite restart,
old-grant rejection and shutdown checks. The native grant rotated at
60.2 seconds. The no-library guest refused startup. The longer native
soak and physical machines without Java were outside this run.

| Local artifact | SHA-256 |
| --- | --- |
| JVM ZIP | `95ae374d1fb0f470163f5f70163e0d0f9da18dae3c111891b89da92577601099` |
| Native manifest | `cef4dc84e53fc8fa0cef2a0f29fcfd549b37e20196013a47a10fb89770da33eb` |
| Native executable | `73cc508983e5588029d4cb2484ee95673548e5905c13674824a10c9e63eee779` |
| SQLite JNI | `9c9632b418440d1018e217b8637229453d4337db3a69f2c0523d37dab537d88a` |

These hashes identify one local run. Record fresh digests for a new build.
