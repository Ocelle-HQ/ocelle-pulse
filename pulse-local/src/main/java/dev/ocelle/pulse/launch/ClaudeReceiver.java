// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.launch;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.claude.ClaudeHooks;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import jdk.net.ExtendedSocketOptions;

/** One authenticated OS account, one opt-in provider launch and a finite observation budget. */
final class ClaudeReceiver implements AutoCloseable {
    private static final int MAX_RECORDS = 1024;
    private final String incarnation = Pulse.id();
    private final Presence presence;
    private final Clock clock;
    private final String project;
    private final ClaudeHooks hooks;
    private final UserPrincipal owner;
    private final ServerSocketChannel listener;
    private final Thread worker;
    private long sequence;

    ClaudeReceiver(Presence presence, Clock clock, String project, Instant expiry, Path dir, RunFiles files)
            throws IOException {
        this.presence = presence;
        this.clock = clock;
        this.project = project;
        var scope = new LocalObservations.Scope(project, Pulse.id(), Pulse.id());
        hooks = new ClaudeHooks(new HookBridge(LocalObservations.open(presence, clock, scope, expiry), scope));
        owner = Files.getOwner(dir);
        var socket = dir.resolve("claude.sock");
        listener = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            listener.bind(UnixDomainSocketAddress.of(socket), 8);
            files.remember(socket);
            Files.setPosixFilePermissions(socket, PosixFilePermissions.fromString("rw-------"));
            worker = Thread.startVirtualThread(this::listen);
        } catch (IOException | RuntimeException failure) {
            listener.close();
            throw failure;
        }
    }

    private void listen() {
        while (listener.isOpen() && !Thread.currentThread().isInterrupted()) {
            try (var peer = listener.accept()) {
                if (owner.equals(peer.getOption(ExtendedSocketOptions.SO_PEERCRED).user())) {
                    accept(read(peer));
                }
            } catch (IOException disconnected) {
                // Discard incomplete deliveries. Closing the listener also interrupts accept.
            }
        }
    }

    private static String read(SocketChannel peer) throws IOException {
        var bytes = ByteBuffer.allocate(99);
        try (var selector = Selector.open()) {
            peer.configureBlocking(false);
            peer.register(selector, SelectionKey.OP_READ);
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250);
            while (bytes.hasRemaining()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0 || selector.select(TimeUnit.NANOSECONDS.toMillis(remaining) + 1) == 0) {
                    break;
                }
                selector.selectedKeys().clear();
                if (peer.read(bytes) < 0) {
                    String record = StandardCharsets.US_ASCII.decode(bytes.flip()).toString();
                    return record.endsWith("\n") ? record.substring(0, record.length() - 1) : "";
                }
            }
        }
        return "";
    }

    private void accept(String line) {
        if (line.isEmpty() || sequence >= MAX_RECORDS) {
            return;
        }
        synchronized (presence) {
            var now = clock.instant();
            var stamp = new HookBridge.Stamp(incarnation, Pulse.id(), ++sequence, now.toEpochMilli());
            hooks.submit(presence.snapshot(project, now).position(), stamp, line);
        }
    }

    @Override
    public void close() {
        worker.interrupt();
        try {
            listener.close();
        } catch (IOException failure) {
            System.getLogger(ClaudeReceiver.class.getName()).log(System.Logger.Level.WARNING,
                        "Could not close the Pulse hook receiver.");
        }
    }
}
