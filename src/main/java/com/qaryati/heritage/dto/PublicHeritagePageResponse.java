package com.qaryati.heritage.dto;

import java.util.List;

/** Public Population-compatible envelope; ordering is stable for a fixed dataset, not across request snapshots. */
public record PublicHeritagePageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
    public PublicHeritagePageResponse { content = List.copyOf(content); }
}
