package com.alumni.alumni_connect.config;

import org.flywaydb.core.api.MigrationInfo;

/** Single version contract shared by local-test startup, preflight, and provisioning. */
public final class LocalTestFlywayVersion {
    public static final String EXPECTED = "27";

    private LocalTestFlywayVersion() { }

    public static boolean isCurrent(MigrationInfo current) {
        return current != null && current.getVersion() != null
                && EXPECTED.equals(current.getVersion().getVersion());
    }
}
