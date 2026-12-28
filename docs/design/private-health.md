# Let the supervisor observe local host health privately

[Pulse #42](https://github.com/Ocelle-HQ/ocelle-pulse/issues/42) distinguishes an empty project from an unavailable host.

## Requirements

- FR-01 Expose private SmallRye health checks for startup, readiness and liveness. Reflect failed refresh, closed store, draining and shutdown even when the JVM remains alive.
- FR-02 Make aggregate Micrometer and OpenTelemetry signals explicitly opt-in. Disable external export and automatic collection of environment, filesystem and session values by default. Bound metric dimensions and provide a local capture example.
- FR-03 Verify private access, explicit disablement and absence of sensitive signal data. Document operation, failure recovery and expected overhead.
- NFR-01 Keep health and telemetry outside the domain. Preserve the transport-free startup path, public contract and offline operation.

## Success criteria

- SC-01 An empty functioning host is ready. A controlled storage failure or failed scheduled rotation makes it unready. No operation creates a synthetic session.
- SC-02 Local signal capture observes bounded aggregate changes. Increased session counts do not increase cardinality. A default process performs no external export and untrusted probes disclose no metadata.
