// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.memory;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.domain.Sessions;
import dev.ocelle.pulse.testing.PresenceStoreContract;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class MemoryStoreTest extends PresenceStoreContract {
    @Override
    protected PresenceStore newStore() {
        return new MemoryStore(Duration.ofMinutes(1));
    }

    @Test
    void applicationDependsOnlyOnItsOwnPortsDomainAndJdk() {
        var application = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("dev.ocelle.pulse.application");
        classes().should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", "dev.ocelle.pulse.application..", "dev.ocelle.pulse.domain..")
                .check(application);
    }

    @Test
    void refusesInvalidPositions() {
        var generation = UUID.randomUUID();
        Map<Session.Key, Session> empty = Map.of();
        assertThrows(NullPointerException.class, () -> new Snapshot(null, empty));
        assertThrows(IllegalArgumentException.class, () -> new Snapshot.Position(" ", generation, 0));
        assertThrows(IllegalArgumentException.class, () -> new Snapshot.Position("scope", null, 0));
        assertThrows(IllegalArgumentException.class, () -> new Snapshot.Position("scope", generation, -1));
    }

    @Test
    void nestedChangeCannotOverwriteItsParent() {
        var store = newStore();
        var now = Instant.EPOCH;
        var position = store.reconcile("scope", now).position();
        var later = now.plusSeconds(1);
        Predicate<Sessions> nested = candidate -> {
            store.reconcile("scope", later);
            return true;
        };
        assertThrows(IllegalStateException.class, () -> store.commit(position, now, nested));
        assertEquals(position, store.reconcile("scope", now).position());
    }

    private record FaultyStore(PresenceStore store) implements PresenceStore {
        @Override
        public Snapshot reconcile(String project, Instant now) {
            return store.reconcile(project, now);
        }

        @Override
        public Snapshot commit(Snapshot.Position expected, Instant now, Predicate<Sessions> change) {
            return store.commit(expected, now, candidate -> {
                change.test(candidate);
                return true;
            });
        }
    }

    @Test
    void sameContractCatchesAStorePublishingRejectedChanges() {
        var faulty = new PresenceStoreContract() {
            @Override
            protected PresenceStore newStore() {
                return new FaultyStore(MemoryStoreTest.this.newStore());
            }
        };
        assertThrows(AssertionError.class, faulty::duplicateDoesNotAdvanceRevision);
    }
}
