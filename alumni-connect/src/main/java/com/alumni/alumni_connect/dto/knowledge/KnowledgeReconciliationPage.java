package com.alumni.alumni_connect.dto.knowledge;

import java.util.List;

/** Stable, revision-bound page of current contribution snapshots. */
public record KnowledgeReconciliationPage(
        int pageSize,
        long totalRecords,
        String nextCursor,
        boolean hasNext,
        long snapshotRevision,
        List<KnowledgeReconciliationContribution> contributions) {}
