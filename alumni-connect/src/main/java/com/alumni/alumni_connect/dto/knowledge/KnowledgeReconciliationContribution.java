package com.alumni.alumni_connect.dto.knowledge;

/** Owner-scoped response row for the local test reconciliation API. */
public record KnowledgeReconciliationContribution(
        long ownerId,
        KnowledgeReconciliationPayload contribution) {}
