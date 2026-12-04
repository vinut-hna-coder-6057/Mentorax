package com.alumni.alumni_connect.dto.knowledge;

import java.time.LocalDateTime;
import java.util.List;

/** Only contribution fields needed to compare the importer payload and lifecycle state. */
public record KnowledgeReconciliationPayload(
        long id,
        int version,
        Integer publishedVersion,
        String category,
        String title,
        String narrative,
        String companyName,
        String jobRole,
        Integer experienceYear,
        String status,
        boolean studentVisibilityConsent,
        boolean aiRetrievalConsent,
        LocalDateTime publishedAt,
        List<KnowledgeContributionResponse.Entry> entries) {}
