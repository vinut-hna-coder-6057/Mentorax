package com.alumni.alumni_connect.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DatasetV2OwnerRegistryTest {
    private static final String FINGERPRINT =
            "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd";
    private JdbcTemplate jdbc;
    private DatasetV2OwnerRegistry registry;
    private List<Long> registeredOwners;

    @BeforeEach
    void setUp() {
        String url = "jdbc:h2:mem:dataset_v2_registry_" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        DriverManagerDataSource source = new DriverManagerDataSource(url, "sa", "");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, email VARCHAR(254), role VARCHAR(32), "
                + "status VARCHAR(32), email_verified BOOLEAN NOT NULL)");
        jdbc.execute("CREATE TABLE alumni_profiles (user_id BIGINT PRIMARY KEY, approval_status VARCHAR(32))");
        jdbc.execute("CREATE TABLE dataset_v2_registered_owner (dataset_fingerprint CHAR(64) NOT NULL, "
                + "synthetic_id VARCHAR(64) NOT NULL, normalized_email VARCHAR(254) NOT NULL, "
                + "owner_user_id BIGINT NOT NULL, PRIMARY KEY(dataset_fingerprint, synthetic_id), "
                + "UNIQUE(dataset_fingerprint, normalized_email), UNIQUE(dataset_fingerprint, owner_user_id), "
                + "FOREIGN KEY(owner_user_id) REFERENCES users(id) ON DELETE CASCADE)");
        for (int i = 1; i <= 51; i++) {
            jdbc.update("INSERT INTO users VALUES (?, ?, 'ALUMNI', 'APPROVED', TRUE)",
                    i, "person%02d@example.com".formatted(i));
            jdbc.update("INSERT INTO alumni_profiles VALUES (?, 'APPROVED')", i);
        }
        registry = new DatasetV2OwnerRegistry(jdbc, FINGERPRINT);
        registeredOwners = new ArrayList<>();
        for (int i = 1; i <= 50; i++) {
            registry.registerOwner(FINGERPRINT, "SYN_ALUMNI_%03d".formatted(i),
                    "person%02d@example.com".formatted(i), i);
            registeredOwners.add((long) i);
        }
    }

    @Test
    void registeredPinnedBatchOwnersAreAccepted() {
        assertDoesNotThrow(() -> registry.requireExactRegisteredOwnerSet(registeredOwners));
    }

    @Test
    void rejectsArbitraryApprovedAlumnusAndMixedOwnerSet() {
        List<Long> arbitrary = new ArrayList<>(registeredOwners);
        arbitrary.set(49, 51L);
        assertForbidden(arbitrary);

        List<Long> mixed = new ArrayList<>(registeredOwners.subList(0, 49));
        mixed.add(51L);
        assertForbidden(mixed);
    }

    @Test
    void rejectsDuplicateEmptyOversizedAndUnregisteredOwnerSets() {
        List<Long> duplicate = new ArrayList<>(registeredOwners);
        duplicate.set(49, duplicate.get(48));
        assertBadRequest(duplicate);
        assertBadRequest(List.of());
        List<Long> oversized = new ArrayList<>(registeredOwners);
        oversized.add(51L);
        assertBadRequest(oversized);
        assertBadRequest(List.of(999L));
    }

    @Test
    void mappingCannotBeReassignedAndIneligibleOwnerInvalidatesTheBatch() {
        assertThrows(ResponseStatusException.class,
                () -> registry.registerOwner(FINGERPRINT, "SYN_ALUMNI_001", "person01@example.com", 2));
        jdbc.update("UPDATE users SET status='PENDING' WHERE id=1");
        assertForbidden(registeredOwners);
    }

    @Test
    void refusesMappingsForAnyBatchFingerprintOtherThanThePinnedDataset() {
        assertThrows(ResponseStatusException.class,
                () -> registry.registerOwner("0".repeat(64), "SYN_ALUMNI_001",
                        "person01@example.com", 1));
    }

    @Test
    void reconciliationValidationDoesNotMutateMappings() {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM dataset_v2_registered_owner", Integer.class);
        registry.requireExactRegisteredOwnerSet(registeredOwners);
        Integer after = jdbc.queryForObject("SELECT COUNT(*) FROM dataset_v2_registered_owner", Integer.class);
        assertEquals(before, after);
    }

    private void assertForbidden(List<Long> ids) {
        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> registry.requireExactRegisteredOwnerSet(ids));
        assertEquals(403, failure.getStatusCode().value());
    }

    private void assertBadRequest(List<Long> ids) {
        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> registry.requireExactRegisteredOwnerSet(ids));
        assertEquals(400, failure.getStatusCode().value());
    }
}
