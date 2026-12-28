# Bootstrap a standalone Quarkus JVM host

[Issue #36](https://github.com/Ocelle-HQ/ocelle-pulse/issues/36) asks to “Add an opt-in Quarkus module and CDI composition boundary.” The [Pulse charter](../../.kittify/charter/charter.md) requires verified public dependencies, Java 25 and framework-independent domain code.

- FR-01 Resolve the existing Pulse query port through CDI and exercise an empty in-memory project from a packaged JVM process.
- FR-02 Keep all listeners absent. The bootstrap process must start and stop predictably without HTTP or credentials.
- FR-03 Pin and verify public dependencies, document rebuild, smoke, licensing and rollback.
- NFR-01 Keep original launch, API and independent libraries intact. No transport, persistence configuration, release or continuous supervision.
- SC-01 Observe process readiness and successful clean exit within a bounded Linux smoke test, with no listener at readiness.
- SC-02 Verify strict clean build, deliberately missing checksum rejection, existing tests and local launcher smoke.
