package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.config.LocalTestDatabaseGuard;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Records the exact pinned Dataset V2 identity-to-owner association in local-test only. */
@Service
@Profile("local-test")
public class DatasetV2OwnerRegistry {
    private static final int EXPECTED_OWNER_COUNT = 50;

    private final JdbcTemplate jdbc;
    private final String datasetFingerprint;

    public DatasetV2OwnerRegistry(
            JdbcTemplate jdbc,
            @Value("${app.local-test.dataset-v2-fingerprint}") String datasetFingerprint) {
        this.jdbc = jdbc;
        this.datasetFingerprint = datasetFingerprint;
    }

    /** Associate a source-pinned identity only after provisioning/preflight has verified its account. */
    @Transactional
    public void registerOwner(String validatedDatasetFingerprint, String syntheticId,
                              String email, long ownerUserId) {
        if (!LocalTestDatabaseGuard.EXPECTED_DATASET_FINGERPRINT.equals(datasetFingerprint)
                || !datasetFingerprint.equals(validatedDatasetFingerprint)
                || syntheticId == null || syntheticId.isBlank() || email == null || email.isBlank()
                || ownerUserId < 1) {
            throw invalidBatch();
        }
        String normalizedEmail = normalizeEmail(email);
        Integer eligible = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM users u JOIN alumni_profiles ap ON ap.user_id=u.id
                WHERE u.id=? AND LOWER(TRIM(u.email))=? AND u.role='ALUMNI'
                  AND u.status='APPROVED' AND u.email_verified=TRUE
                  AND ap.approval_status='APPROVED'
                """, Integer.class, ownerUserId, normalizedEmail);
        if (eligible == null || eligible != 1) throw invalidBatch();

        List<OwnerMapping> existing = jdbc.query("""
                SELECT synthetic_id, normalized_email, owner_user_id
                FROM dataset_v2_registered_owner
                WHERE dataset_fingerprint=? AND synthetic_id=?
                """, (rs, row) -> new OwnerMapping(
                rs.getString("synthetic_id"), rs.getString("normalized_email"),
                rs.getLong("owner_user_id")), datasetFingerprint, syntheticId);
        if (!existing.isEmpty()) {
            OwnerMapping mapping = existing.getFirst();
            if (mapping.ownerUserId() != ownerUserId
                    || !mapping.normalizedEmail().equals(normalizedEmail)) throw invalidBatch();
            return;
        }
        try {
            jdbc.update("""
                    INSERT INTO dataset_v2_registered_owner
                        (dataset_fingerprint, synthetic_id, normalized_email, owner_user_id)
                    VALUES (?, ?, ?, ?)
                    """, datasetFingerprint, syntheticId, normalizedEmail, ownerUserId);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            // Never reassign an identity or an account when uniqueness constraints conflict.
            throw invalidBatch();
        }
    }

    /** Require the request to name precisely all 50 active, server-registered batch owners. */
    @Transactional(readOnly = true)
    public void requireExactRegisteredOwnerSet(List<Long> requestedOwnerIds) {
        if (requestedOwnerIds == null || requestedOwnerIds.size() != EXPECTED_OWNER_COUNT
                || requestedOwnerIds.stream().anyMatch(id -> id == null || id < 1)
                || new HashSet<>(requestedOwnerIds).size() != EXPECTED_OWNER_COUNT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Owner set must contain exactly 50 distinct positive IDs");
        }
        List<Long> registered = jdbc.query("""
                SELECT r.owner_user_id
                FROM dataset_v2_registered_owner r
                JOIN users u ON u.id=r.owner_user_id
                JOIN alumni_profiles ap ON ap.user_id=u.id
                WHERE r.dataset_fingerprint=? AND LOWER(TRIM(u.email))=r.normalized_email
                  AND u.role='ALUMNI'
                  AND u.status='APPROVED' AND u.email_verified=TRUE
                  AND ap.approval_status='APPROVED'
                ORDER BY r.owner_user_id
                """, (rs, row) -> rs.getLong(1), datasetFingerprint);
        if (registered.size() != EXPECTED_OWNER_COUNT
                || !new HashSet<>(registered).equals(new HashSet<>(requestedOwnerIds))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Owner set is not the complete registered Dataset V2 batch");
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException invalidBatch() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "Dataset V2 owner mapping is invalid or conflicts with a registered mapping");
    }

    private record OwnerMapping(String syntheticId, String normalizedEmail, long ownerUserId) { }
}
