CREATE TABLE knowledge_reconciliation_revision (
    id TINYINT NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL
);

INSERT INTO knowledge_reconciliation_revision (id, revision) VALUES (1, 0);

CREATE TABLE dataset_v2_registered_owner (
    dataset_fingerprint CHAR(64) NOT NULL,
    synthetic_id VARCHAR(64) NOT NULL,
    normalized_email VARCHAR(254) NOT NULL,
    owner_user_id BIGINT NOT NULL,
    PRIMARY KEY (dataset_fingerprint, synthetic_id),
    UNIQUE KEY uq_dataset_v2_registered_owner_email (dataset_fingerprint, normalized_email),
    UNIQUE KEY uq_dataset_v2_registered_owner_user (dataset_fingerprint, owner_user_id),
    CONSTRAINT fk_dataset_v2_registered_owner_user
        FOREIGN KEY (owner_user_id) REFERENCES users (id) ON DELETE CASCADE
);
