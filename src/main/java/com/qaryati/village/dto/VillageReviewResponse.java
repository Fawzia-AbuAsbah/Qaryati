package com.qaryati.village.dto;

import java.util.List;

/** ADMIN-only review envelope. Every field below is covered by reviewToken. */
public record VillageReviewResponse(VillageResponse village, List<VillageNameResponse> names,
        List<VillageRelationResponse> relations, List<VillageReviewSourceResponse> sources, String reviewToken) {
    public record VillageReviewSourceResponse(Long sourceId, String claimNote) {}
}
