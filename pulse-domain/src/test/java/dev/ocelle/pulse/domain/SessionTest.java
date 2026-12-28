// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import dev.ocelle.pulse.domain.Session.Activity;
import java.time.Instant;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

class SessionTest {
    private static final Instant LIMIT = Instant.EPOCH;

    @Test
    void expiryIsExclusive() {
        var idle = new Session(Activity.IDLE, false, LIMIT);
        assertTrue(idle.availableAt(LIMIT.minusNanos(1)));
        assertFalse(idle.availableAt(LIMIT));
        assertFalse(new Session(Activity.IDLE, true, LIMIT).availableAt(LIMIT.minusSeconds(1)));
        assertFalse(new Session(Activity.WAITING_FOR_PERMISSION, false, LIMIT).availableAt(LIMIT.minusSeconds(1)));
    }

    @Property
    void onlyUnassignedIdleSessionsCanBeAvailable(@ForAll Activity activity, @ForAll boolean assigned) {
        var session = new Session(activity, assigned, LIMIT);
        assertEquals(activity == Activity.IDLE && !assigned, session.availableAt(LIMIT.minusSeconds(1)));
    }

    @Property
    void expiredSessionsNeverCount(@ForAll int seconds) {
        var session = new Session(Activity.IDLE, false, LIMIT);
        assertFalse(session.availableAt(LIMIT.plusSeconds(Integer.toUnsignedLong(seconds))));
    }

    @Test
    void domainDependsOnlyOnItselfAndTheJdk() {
        var domain = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("dev.ocelle.pulse.domain");
        classes().should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", "dev.ocelle.pulse.domain..").check(domain);
    }
}
