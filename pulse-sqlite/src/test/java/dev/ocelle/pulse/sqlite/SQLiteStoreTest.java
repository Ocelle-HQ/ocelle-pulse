// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.testing.PresenceStoreContract;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.io.TempDir;

class SQLiteStoreTest extends PresenceStoreContract {
    @TempDir Path directory;

    @Override
    protected PresenceStore newStore() {
        return new SQLiteStore(directory.resolve(UUID.randomUUID() + ".db"), Duration.ofMinutes(1));
    }
}
