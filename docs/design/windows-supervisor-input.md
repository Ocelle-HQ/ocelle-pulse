# Check inherited producer input on Windows

[Pulse #69](https://github.com/Ocelle-HQ/ocelle-pulse/issues/69) removes the Linux procfs dependency from the Windows input check. Windows QA at 24e57a9 failed before the supervisor could submit a frame.

## Requirements

- FR-01 Inspect stdin only when the supervisor configures a source. On Windows x64, check the borrowed handle without consuming data, taking ownership or waiting for the first frame.
- FR-02 Require the readable server end of a single-instance byte pipe. Reject missing input, files, consoles and unusable handles before opening the store. Keep the existing Linux procfs check.
- NFR-01 The trusted supervisor creates a private anonymous pipe and controls inheritance. Handle metadata alone cannot identify its writer. Keep the same bounded parser, launch scope and revocation on EOF.

## Success criteria

- SC-01 Run a child JVM with a pipe. Require readiness before sending a synthetic frame, then close the writer and observe clean exit. Reject identical data supplied through a regular file.
- SC-02 Run the transport tests on native Windows with Java 25. During the [packaged rehearsal](https://github.com/Ocelle-HQ/ocelle-pulse/issues/70), confirm the admitted session through an authenticated snapshot and verify shutdown. Simulated native calls cannot establish Windows compatibility.
