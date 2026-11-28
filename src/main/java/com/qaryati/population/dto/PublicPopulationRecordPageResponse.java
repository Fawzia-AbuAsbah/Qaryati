package com.qaryati.population.dto;

import java.util.List;

/** Bounded public pagination envelope for one eligible Village's verified population records. */
public record PublicPopulationRecordPageResponse(
        List<PublicPopulationRecordResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
    public PublicPopulationRecordPageResponse {
        content = List.copyOf(content);
    }
}
