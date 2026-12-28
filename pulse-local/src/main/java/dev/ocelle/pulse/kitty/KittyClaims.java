// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.kitty;

import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.domain.Session.Liveness;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Trusted local host query. This view does not own the work lane or change assignment. */
public final class KittyClaims {
    private static final Pattern OPAQUE = Pattern.compile("[0-9a-f]{32}");
    private static final String DENIED = "Read denied";
    private static final Duration FRESHNESS = Duration.ofSeconds(30);

    public enum State { CONFIRMED, UNRESOLVED, STALE, AMBIGUOUS }

    public record Work(String project, String mission, String wp) {
        public Work {
            opaque(project);
            opaque(mission);
            if (!wp.matches("WP[0-9]{2,3}")) {
                throw new IllegalArgumentException("Invalid work package");
            }
        }
    }

    /** A trusted launcher observed this specific work-to-incarnation binding. */
    public record Claim(Work work, Key session, Instant observedAt, Instant expiresAt) {
        public Claim {
            if (!work.project().equals(session.project()) || !observedAt.isBefore(expiresAt)) {
                throw new IllegalArgumentException("Invalid claim scope or lifetime");
            }
            opaque(session.provider());
            opaque(session.sessionId());
            opaque(session.incarnation());
        }
    }

    public record Link(State state, Optional<Key> session) {
        private static Link absent(State state) {
            return new Link(state, Optional.empty());
        }
    }

    /** Retains only the sanitized status verdict and explicit host evidence. */
    public static final class Report {
        private final Work work;
        private final KittyStatus status;
        private final Instant captured;
        private final List<Claim> claims;

        private Report(Work work, KittyStatus status, Instant captured, List<Claim> claims) {
            this.work = work;
            this.status = status;
            this.captured = Objects.requireNonNull(captured);
            this.claims = List.copyOf(claims);
        }

        public static Report read(Work work, String expectedSlug, String version, byte[] json,
                                  Instant captured, List<Claim> claims) {
            var status = KittyStatus.read(work.wp(), expectedSlug, version, json);
            return new Report(work, status, captured, claims);
        }
    }

    public static final class Permit {
        private Permit() {}
    }

    public record Binding(KittyClaims endpoint, Permit permit) {}

    private final String project;
    private final Instant expires;
    private final InstantSource clock;
    private final PresenceQueries presence;
    private final Function<Work, Report> latest;
    private final Permit permit = new Permit();

    private KittyClaims(String project, Instant expires, InstantSource clock,
                        PresenceQueries presence, Function<Work, Report> latest) {
        opaque(project);
        this.project = project;
        this.expires = expires;
        this.clock = clock;
        this.presence = presence;
        this.latest = latest;
    }

    public static Binding open(String project, Instant expires, InstantSource clock,
                               PresenceQueries presence, Function<Work, Report> latest) {
        var endpoint = new KittyClaims(project, expires, clock, presence, latest);
        return new Binding(endpoint, endpoint.permit);
    }

    private static void opaque(String value) {
        if (!OPAQUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Expected opaque identifier");
        }
    }

    public Link query(Permit presented, Work work) {
        if (presented != permit || !project.equals(work.project())) {
            throw new SecurityException(DENIED);
        }
        authorizedTime();
        var report = lookup(work);
        var now = authorizedTime();
        if (report == null || !report.work.equals(work) || report.status == KittyStatus.INACTIVE) {
            return Link.absent(State.UNRESOLVED);
        }
        if (report.status == KittyStatus.STALE || !fresh(report.captured, now)) {
            return Link.absent(State.STALE);
        }
        var relevant = report.claims.stream().filter(claim -> claim.work().equals(work)).toList();
        if (relevant.isEmpty()) {
            return Link.absent(State.UNRESOLVED);
        }
        var candidates = relevant.stream().filter(claim -> fresh(claim.observedAt(), now))
                .filter(claim -> now.isBefore(claim.expiresAt())).map(Claim::session).distinct().toList();
        if (candidates.isEmpty()) {
            return Link.absent(State.STALE);
        }
        if (candidates.size() > 1) {
            return Link.absent(State.AMBIGUOUS);
        }
        return resolve(candidates.getFirst(), relevant, report.captured, now);
    }

    private Report lookup(Work work) {
        try {
            return latest.apply(work);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private Instant authorizedTime() {
        var now = clock.instant();
        if (!now.isBefore(expires)) {
            throw new SecurityException(DENIED);
        }
        return now;
    }

    private Link resolve(Key key, List<Claim> relevant, Instant captured, Instant now) {
        Snapshot snapshot;
        try {
            snapshot = presence.snapshot(project, now);
        } catch (RuntimeException unavailable) {
            authorizedTime();
            return Link.absent(State.UNRESOLVED);
        }
        var checked = authorizedTime();
        if (!project.equals(snapshot.position().project())) {
            throw new SecurityException(DENIED);
        }
        if (!fresh(captured, checked) || relevant.stream().noneMatch(claim -> claim.session().equals(key)
                && fresh(claim.observedAt(), checked) && checked.isBefore(claim.expiresAt()))) {
            return Link.absent(State.STALE);
        }
        var session = snapshot.sessions().get(key);
        if (session == null || session.liveness() != Liveness.LIVE) {
            return Link.absent(State.STALE);
        }
        return new Link(State.CONFIRMED, Optional.of(key));
    }

    private static boolean fresh(Instant observed, Instant now) {
        var age = Duration.between(observed, now);
        return !age.isNegative() && age.compareTo(FRESHNESS) < 0;
    }
}
