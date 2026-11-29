package com.qaryati.dataquality.api;

import java.util.List;

/**
 * Data Quality facts and records needed by the Village module's canonical verification workflow.
 * All methods join the caller's transaction (REQUIRED). The caller must already hold the village
 * row lock; Data Quality writes that affect verification readiness (source links, conflict creation)
 * acquire the same lock, so these reads cannot race with them.
 */
public interface VillageVerificationSupport {
    /** Persisted associations ordered by source ID, including legacy/invalid IDs for review. */
    List<VillageSourceLink> sourceLinks(Long villageId);

    /** True when a VILLAGE data conflict for this village is OPEN or IN_REVIEW. */
    boolean hasUnresolvedConflicts(Long villageId);

    /**
     * Records the matching verification decision (VERIFIED for VERIFY, NEEDS_REVISION for REOPEN)
     * with the authenticated ADMIN as reviewer. Failures propagate so the transition rolls back.
     */
    void recordCanonicalDecision(Long villageId, VillageVerificationAction action, String reason);
}
