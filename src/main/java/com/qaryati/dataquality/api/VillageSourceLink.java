package com.qaryati.dataquality.api;

/** A persisted village-source association. Source existence does not establish credibility. */
public record VillageSourceLink(Long sourceId, String claimNote) {
    public VillageSourceLink {
        if (sourceId == null) throw new IllegalArgumentException("Source ID is required");
    }
}
