package com.alumni.alumni_connect.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LocalTestDatabaseGuardTest {
    private MockEnvironment validEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("local-test");
        return environment
                .withProperty("spring.datasource.url", LocalTestDatabaseGuard.EXPECTED_URL)
                .withProperty("spring.datasource.username", LocalTestDatabaseGuard.EXPECTED_USERNAME)
                .withProperty("spring.datasource.password", "test-only")
                .withProperty("server.address", "127.0.0.1")
                .withProperty("DB_CA_PEM_PATH", "local_test_data/mysql-tls/ca.pem")
                .withProperty(LocalTestDatabaseGuard.VERIFICATION_TOKEN_PROPERTY,
                        "local-test-verification-token-placeholder-0123456789")
                .withProperty(LocalTestDatabaseGuard.PROVISIONING_TOKEN_PROPERTY,
                        "local-test-provisioning-token-placeholder-0123456789")
                .withProperty("app.local-test.dataset-v2-fingerprint",
                        LocalTestDatabaseGuard.EXPECTED_DATASET_FINGERPRINT)
                .withProperty("app.local-test.synthetic-email-domain", "example.com")
                .withProperty("app.auth.email-verification-required", "true")
                .withProperty("app.email-outbox.enabled", "false")
                .withProperty("spring.flyway.enabled", "true");
    }

    @Test
    void acceptsOnlyPinnedLocalTestDatasourceWithTlsAndFlyway() {
        assertDoesNotThrow(() -> LocalTestDatabaseGuard.validate(validEnvironment()));
    }

    @Test
    void rejectsRemoteOrOverriddenDatasource() {
        MockEnvironment environment = validEnvironment()
                .withProperty("spring.datasource.url",
                        "jdbc:mysql://shared-db.example.test:3306/defaultdb?sslMode=VERIFY_IDENTITY");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(environment));
    }

    @Test
    void rejectsMissingPasswordAndDisabledMigrations() {
        MockEnvironment missingPassword = validEnvironment()
                .withProperty("spring.datasource.password", " ");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(missingPassword));

        MockEnvironment migrationsDisabled = validEnvironment()
                .withProperty("spring.flyway.enabled", "false");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(migrationsDisabled));
    }

    @Test
    void rejectsManualMigrationLocationOverrides() {
        MockEnvironment environment = validEnvironment()
                .withProperty("spring.flyway.locations", "classpath:db/shared");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(environment));
    }

    @Test
    void rejectsNonLoopbackBindAndMissingVerificationToken() {
        MockEnvironment remoteBind = validEnvironment().withProperty("server.address", "0.0.0.0");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(remoteBind));

        MockEnvironment missingToken = validEnvironment()
                .withProperty(LocalTestDatabaseGuard.VERIFICATION_TOKEN_PROPERTY, " ");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(missingToken));
    }

    @Test
    void rejectsEmailVerificationBypassOrEnabledEmailDelivery() {
        MockEnvironment verificationDisabled = validEnvironment()
                .withProperty("app.auth.email-verification-required", "false");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(verificationDisabled));

        MockEnvironment emailDeliveryEnabled = validEnvironment()
                .withProperty("app.email-outbox.enabled", "true");
        assertThrows(IllegalStateException.class, () -> LocalTestDatabaseGuard.validate(emailDeliveryEnabled));
    }

    @Test
    void rejectsMissingProvisioningTokenOrDatasetFingerprintOverride() {
        MockEnvironment missingProvisioningToken = validEnvironment()
                .withProperty(LocalTestDatabaseGuard.PROVISIONING_TOKEN_PROPERTY, " ");
        assertThrows(IllegalStateException.class,
                () -> LocalTestDatabaseGuard.validate(missingProvisioningToken));

        MockEnvironment changedDataset = validEnvironment()
                .withProperty("app.local-test.dataset-v2-fingerprint", "a".repeat(64));
        assertThrows(IllegalStateException.class,
                () -> LocalTestDatabaseGuard.validate(changedDataset));
    }

    @Test
    void rejectsDatasourceOverridePropertiesEvenWhenPinnedUrlIsPresent() {
        MockEnvironment overridden = validEnvironment()
                .withProperty("spring.datasource.hikari.jdbc-url",
                        "jdbc:mysql://remote.invalid:3306/defaultdb");
        assertThrows(IllegalStateException.class,
                () -> LocalTestDatabaseGuard.validate(overridden));
    }
}
