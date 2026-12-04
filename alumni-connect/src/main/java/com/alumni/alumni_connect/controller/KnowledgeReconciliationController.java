package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeReconciliationPage;
import com.alumni.alumni_connect.service.KnowledgeContributionService;
import com.alumni.alumni_connect.service.DatasetV2OwnerRegistry;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Local-only admin read API used by the Dataset V2 reconciliation utility. */
@RestController
@Profile("local-test")
public class KnowledgeReconciliationController {
    private final KnowledgeContributionService contributions;
    private final DatasetV2OwnerRegistry ownerRegistry;

    public KnowledgeReconciliationController(
            KnowledgeContributionService contributions, DatasetV2OwnerRegistry ownerRegistry) {
        this.contributions = contributions;
        this.ownerRegistry = ownerRegistry;
    }

    @GetMapping("/api/admin/knowledge/reconciliation")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<KnowledgeReconciliationPage> page(
            @RequestParam List<Long> ownerIds,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String cursor) {
        ownerRegistry.requireExactRegisteredOwnerSet(ownerIds);
        KnowledgeReconciliationPage result = contributions.listForReconciliation(ownerIds, size, cursor);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
