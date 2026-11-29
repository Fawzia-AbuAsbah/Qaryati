package com.qaryati.dataquality.api;

import java.util.List;
import java.util.Set;

/** Transition metadata only: no names, descriptions, coordinates, claim notes or other editorial text. */
public record VillageVerificationAuditSnapshot(String status, boolean archived, List<Long> sourceIds,
        String reviewedContentHash) {
    public VillageVerificationAuditSnapshot {
        if (status == null || !Set.of("DRAFT", "UNDER_REVIEW", "VERIFIED", "REJECTED").contains(status)
                || sourceIds == null || sourceIds.stream().anyMatch(id -> id == null)
                || reviewedContentHash == null || !reviewedContentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid village verification audit snapshot");
        }
        sourceIds = sourceIds.stream().distinct().sorted().toList();
    }
}
