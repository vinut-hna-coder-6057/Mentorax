package com.alumni.alumni_connect.config;

import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalTestFlywayVersionTest {
    @Test
    void acceptsOnlyCurrentV27AndRejectsMissingOrIncorrectMigrationState() {
        MigrationInfo v27 = current("27");
        MigrationInfo v26 = current("26");
        MigrationInfo wrong = current("28");
        when(v27.getVersion()).thenReturn(MigrationVersion.fromVersion("27"));
        when(v26.getVersion()).thenReturn(MigrationVersion.fromVersion("26"));
        when(wrong.getVersion()).thenReturn(MigrationVersion.fromVersion("28"));

        assertTrue(LocalTestFlywayVersion.isCurrent(v27));
        assertFalse(LocalTestFlywayVersion.isCurrent(v26));
        assertFalse(LocalTestFlywayVersion.isCurrent(wrong));
        assertFalse(LocalTestFlywayVersion.isCurrent(null));

        MigrationInfo noVersion = mock(MigrationInfo.class);
        assertFalse(LocalTestFlywayVersion.isCurrent(noVersion));
    }

    private static MigrationInfo current(String version) {
        MigrationInfo info = mock(MigrationInfo.class);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion(version));
        return info;
    }
}
