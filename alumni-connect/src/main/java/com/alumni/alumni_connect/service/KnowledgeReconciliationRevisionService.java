package com.alumni.alumni_connect.service;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Advances the local reconciliation snapshot marker in the caller's write transaction. */
@Service
public class KnowledgeReconciliationRevisionService {
    public static final String TEST_ENABLE_PROPERTY =
            "app.knowledge-reconciliation.revision-tracking-enabled";

    private final JdbcTemplate jdbc;
    private final Environment environment;

    public KnowledgeReconciliationRevisionService(JdbcTemplate jdbc, Environment environment) {
        this.jdbc = jdbc;
        this.environment = environment;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void advanceForRelevantMutation() {
        boolean enabled = environment.acceptsProfiles(Profiles.of("local-test"))
                || environment.getProperty(TEST_ENABLE_PROPERTY, Boolean.class, false);
        if (!enabled) return;
        int updated = jdbc.update(
                "UPDATE knowledge_reconciliation_revision SET revision=revision+1 WHERE id=1");
        if (updated != 1) {
            throw new IllegalStateException("Knowledge reconciliation revision row is missing");
        }
    }
}
