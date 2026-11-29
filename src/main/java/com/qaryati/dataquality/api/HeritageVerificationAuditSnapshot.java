package com.qaryati.dataquality.api;

import java.util.List;
import java.util.Set;

/** Transition metadata only. No descriptions, coordinates, citations or other editorial content.
 * Persisted legacy source IDs are retained for withdrawal/repair; VERIFY requires positive IDs. */
public record HeritageVerificationAuditSnapshot(Long villageId, String verificationStatus,
        List<Long> sourceIds, String reviewedContentHash) {
    public HeritageVerificationAuditSnapshot {
        if (villageId == null || villageId <= 0 || verificationStatus == null
                || !Set.of("DRAFT", "UNDER_REVIEW", "VERIFIED", "REJECTED", "DISPUTED").contains(verificationStatus)
                || sourceIds == null || sourceIds.stream().anyMatch(id -> id == null)
                || reviewedContentHash == null || !reviewedContentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid Heritage verification audit snapshot");
        }
        sourceIds = sourceIds.stream().distinct().sorted().toList();
    }
}
