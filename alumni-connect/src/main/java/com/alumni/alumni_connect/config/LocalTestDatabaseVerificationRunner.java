package com.alumni.alumni_connect.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/** Local-only startup check; exposes no HTTP endpoint and prints no credentials. */
@Component
@Profile("local-test")
public final class LocalTestDatabaseVerificationRunner implements ApplicationRunner {
    private final DataSource dataSource;
    private final Flyway flyway;

    public LocalTestDatabaseVerificationRunner(DataSource dataSource, Flyway flyway) {
        this.dataSource = dataSource;
        this.flyway = flyway;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            String jdbcUrl = connection.getMetaData().getURL();
            String catalog = connection.getCatalog();
            if (!LocalTestDatabaseGuard.EXPECTED_URL.equals(jdbcUrl)
                    || !"mentorax_test".equals(catalog)) {
                throw new IllegalStateException("Connected datasource is outside the pinned local test database");
            }

            String cipher;
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
                if (!result.next()) throw new IllegalStateException("Could not verify the MySQL TLS session");
                cipher = result.getString(2);
            }
            if (cipher == null || cipher.isBlank()) {
                throw new IllegalStateException("The local-test MySQL session is not using TLS");
            }

            long userCount;
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM users")) {
                if (!result.next()) throw new IllegalStateException("Could not verify local test account count");
                userCount = result.getLong(1);
            }

            MigrationInfo current = flyway.info().current();
            if (!LocalTestFlywayVersion.isCurrent(current)) {
                throw new IllegalStateException("Local-test Flyway migrations did not reach shared schema version 27");
            }
            long applied = flyway.info().applied().length;
            System.out.printf(
                    "MENTORAX_LOCAL_DB_VERIFIED host=127.0.0.1 port=3309 schema=mentorax_test "
                            + "tls=VERIFY_IDENTITY cipher=active flyway_current=%s applied_migrations=%d users=%d%n",
                    current.getVersion().getVersion(), applied, userCount);
        }
    }
}
