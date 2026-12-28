// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.speckit;

import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.domain.Session.Key;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Project-scoped, read-only host query. Only the trusted host supplies workflow and link evidence. */
public final class SpecKitLinks {
    private static final Pattern OPAQUE = Pattern.compile("[0-9a-f]{32}");
    private static final Duration FRESHNESS = Duration.ofSeconds(30);
    private static final Pattern TASK_ID = Pattern.compile("T[0-9]{3}");

    private SpecKitLinks() {}

    public enum Checkbox { OPEN, CHECKED, UNKNOWN }
    public enum Status { CONFIRMED, UNRESOLVED, STALE, AMBIGUOUS }

    public record Task(String project, String feature, String id) {
        public Task {
            requireOpaque(project);
            requireOpaque(feature);
            if (!TASK_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid task number");
            }
        }
    }

    /** Explicit, host-verified binding with an exclusive deadline. */
    public record Evidence(Task task, Key session, Instant observedAt, Instant expiresAt) {
        public Evidence {
            requireOpaque(session.provider());
            requireOpaque(session.sessionId());
            requireOpaque(session.incarnation());
            if (!task.project().equals(session.project()) || !observedAt.isBefore(expiresAt)) {
                throw new IllegalArgumentException("Invalid link evidence");
            }
        }

        boolean currentAt(Instant now) {
            return fresh(observedAt, now) && now.isBefore(expiresAt);
        }
    }

    public record Link(Checkbox checkbox, Status status, Optional<Key> session) {}

    /** Discard raw content during construction. No paths or descriptions are retained. */
    public static final class Input {
        private final Task requested;
        private final Instant captured;
        private final Map<String, Checkbox> tasks;
        private final List<Evidence> links;

        public Input(Task requested, Instant captured, String version, byte[] markdown, List<Evidence> links)
                throws IOException {
            this.requested = requested;
            this.captured = Objects.requireNonNull(captured);
            tasks = "1.5.1".equals(version) ? TaskFile.read(markdown) : Map.of();
            this.links = List.copyOf(links);
        }
    }

    @FunctionalInterface
    public interface Source {
        Input read(Task task) throws IOException;
    }

    public static final class Permit {
        private Permit() {}
    }

    @FunctionalInterface
    public interface Query {
        Link resolve(Permit permit, Task task);
    }

    public record Binding(Query query, Permit permit) {}

    public static Binding open(String project, Instant expiresAt, InstantSource clock, PresenceQueries presence, Source source) {
        requireOpaque(project);
        var permit = new Permit();
        Query query = (presented, task) -> {
            if (presented != permit || !project.equals(task.project())) {
                throw new SecurityException("Task lookup not authorised");
            }
            checkTime(clock, expiresAt);
            Input input;
            try {
                input = source.read(task);
            } catch (IOException | RuntimeException unavailable) {
                input = null;
            }
            var result = resolve(task, input, presence, checkTime(clock, expiresAt));
            var checked = checkTime(clock, expiresAt);
            if (result.status() == Status.CONFIRMED && !stillCurrent(input, result, checked)) {
                return new Link(Checkbox.UNKNOWN, Status.STALE, Optional.empty());
            }
            return result;
        };
        return new Binding(query, permit);
    }

    private static Instant checkTime(InstantSource clock, Instant expiresAt) {
        var now = clock.instant();
        if (!now.isBefore(expiresAt)) {
            throw new SecurityException("Task lookup expired");
        }
        return now;
    }

    private static boolean stillCurrent(Input input, Link result, Instant now) {
        var selected = result.session().orElseThrow();
        return fresh(input.captured, now) && input.links.stream()
                .filter(link -> link.task().equals(input.requested))
                .filter(link -> link.session().equals(selected))
                .anyMatch(link -> link.currentAt(now));
    }

    private static Link resolve(Task task, Input input, PresenceQueries presence, Instant now) {
        if (input == null || !task.equals(input.requested)) {
            return new Link(Checkbox.UNKNOWN, Status.UNRESOLVED, Optional.empty());
        }
        if (!fresh(input.captured, now)) {
            return new Link(Checkbox.UNKNOWN, Status.STALE, Optional.empty());
        }
        var checkbox = input.tasks.get(task.id());
        if (checkbox == null) {
            return new Link(Checkbox.UNKNOWN, Status.UNRESOLVED, Optional.empty());
        }
        if (checkbox == Checkbox.UNKNOWN) {
            return new Link(checkbox, Status.AMBIGUOUS, Optional.empty());
        }
        return correlate(task, input.links, checkbox, presence, now);
    }

    private static Link correlate(Task task, List<Evidence> evidence, Checkbox checkbox,
                                  PresenceQueries presence, Instant now) {
        var current = new HashSet<Key>();
        var missing = Status.UNRESOLVED;
        for (var link : evidence) {
            if (link.task().equals(task)) {
                missing = Status.STALE;
                if (link.currentAt(now)) {
                    current.add(link.session());
                }
            }
        }
        if (current.isEmpty()) {
            return new Link(checkbox, missing, Optional.empty());
        }
        if (current.size() > 1) {
            return new Link(checkbox, Status.AMBIGUOUS, Optional.empty());
        }
        var key = current.iterator().next();
        Session facts;
        try {
            facts = presence.snapshot(task.project(), now).sessions().get(key);
        } catch (RuntimeException unavailable) {
            return new Link(checkbox, Status.UNRESOLVED, Optional.empty());
        }
        if (facts == null || facts.liveness() != Session.Liveness.LIVE) {
            return new Link(checkbox, Status.STALE, Optional.empty());
        }
        return new Link(checkbox, Status.CONFIRMED, Optional.of(key));
    }

    private static boolean fresh(Instant observedAt, Instant now) {
        var age = Duration.between(observedAt, now);
        return !age.isNegative() && age.compareTo(FRESHNESS) < 0;
    }

    private static void requireOpaque(String value) {
        if (!OPAQUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Expected opaque identifier");
        }
    }
}
