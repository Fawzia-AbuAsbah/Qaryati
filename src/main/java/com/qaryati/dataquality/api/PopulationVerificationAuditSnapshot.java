package com.qaryati.dataquality.api;

import java.util.Set;

/** Transition metadata only: identifiers, status and the reviewed content hash. No notes or other free text. */
public record PopulationVerificationAuditSnapshot(Long villageId, Long sourceId, String status, String reviewedContentHash) {
    public PopulationVerificationAuditSnapshot {
        if (villageId == null || villageId <= 0 || sourceId == null || status == null
                || !Set.of("DRAFT", "UNDER_REVIEW", "VERIFIED", "REJECTED", "DISPUTED").contains(status)
                || reviewedContentHash == null || !reviewedContentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid population verification audit snapshot");
        }
    }
}
