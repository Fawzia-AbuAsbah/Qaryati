package com.qaryati.dataquality.api;

/** Synchronous audit append using the current authenticated, enabled database user. */
public interface AuditWriter {
    /** REQUIRED transitions; failures must propagate to the owning mutation transaction. */
    void recordVillageHistoryVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason);
    void recordHistoricalEventVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason);
    void recordHeritageSiteVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason);
    void recordCulturalHeritageVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason);
    /** REQUIRED; complete exact text snapshots, CREATE after only, UPDATE both, DELETE before only. */
    void recordCulturalHeritage(Long culturalHeritageId, AuditAction action,
            CulturalHeritageAuditSnapshot before, CulturalHeritageAuditSnapshot after);
    /** REQUIRED, atomic with caller mutation; CREATE after only, UPDATE both, DELETE before only. */
    void recordVillageHistory(Long historyId, AuditAction action,
            VillageHistoryAuditSnapshot before, VillageHistoryAuditSnapshot after);
    /** REQUIRED; CREATE requires after only, UPDATE both, DELETE before only. */
    void recordHeritageSite(Long siteId, AuditAction action,
            HeritageSiteAuditSnapshot before, HeritageSiteAuditSnapshot after);
    /** REQUIRED; CREATE requires after only, UPDATE both, DELETE before only. */
    void recordHistoricalEvent(Long eventId, AuditAction action,
            HistoricalEventAuditSnapshot before, HistoricalEventAuditSnapshot after);
    /** REQUIRED; CREATE after only, UPDATE both, DELETE before only. */
    void recordAgriculturalProduct(Long productId, AuditAction action,
            AgriculturalProductAuditSnapshot before, AgriculturalProductAuditSnapshot after);
    /** REQUIRED; CREATE after only, UPDATE both, DELETE before only. */
    void recordVillageAgriculture(Long relationId, AuditAction action,
            VillageAgricultureAuditSnapshot before, VillageAgricultureAuditSnapshot after);
    /** REQUIRED; CREATE after only, UPDATE both, DELETE before only. */
    void recordEconomicActivity(Long activityId, AuditAction action,
            EconomicActivityAuditSnapshot before, EconomicActivityAuditSnapshot after);
    /** REQUIRED; CREATE after only, UPDATE both, DELETE before only. */
    void recordCommunityFacility(Long facilityId, AuditAction action,
            CommunityFacilityAuditSnapshot before, CommunityFacilityAuditSnapshot after);
    /** REQUIRED; DELETE represents a soft archive and records an explicit archive reason. */
    void recordVillage(Long villageId, AuditAction action,
            VillageAuditSnapshot before, VillageAuditSnapshot after);
    /** REQUIRED; VERIFY is stored as VERIFY, REOPEN as UPDATE with the mandatory reason. */
    void recordVillageVerification(Long villageId, VillageVerificationAction action,
            VillageVerificationAuditSnapshot before, VillageVerificationAuditSnapshot after, String reason);
    /** REQUIRED; VERIFY is stored as VERIFY, REOPEN as UPDATE with the mandatory reason. */
    void recordPopulationVerification(Long recordId, PopulationVerificationAction action,
            PopulationVerificationAuditSnapshot before, PopulationVerificationAuditSnapshot after, String reason);
    /**
     * Joins the caller's transaction (REQUIRED). The owning service must place its
     * mutation and this call in one transaction and propagate failures for atomic rollback.
     * Standalone calls create their own transaction. Null snapshots denote absent state.
     * entityType is a stable uppercase identifier, never user-entered text or a secret.
     * Target existence is owned by the caller; DELETE audits may outlive their target.
     */
    void record(String entityType, Long entityId, AuditAction action,
                AuditSnapshot before, AuditSnapshot after);
}
