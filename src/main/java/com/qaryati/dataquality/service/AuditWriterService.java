package com.qaryati.dataquality.service;

import com.qaryati.dataquality.api.AuditAction;
import com.qaryati.dataquality.api.HeritageSiteAuditSnapshot;
import com.qaryati.dataquality.api.AuditSnapshot;
import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.HistoricalEventAuditSnapshot;
import com.qaryati.dataquality.api.AgriculturalProductAuditSnapshot;
import com.qaryati.dataquality.api.VillageAgricultureAuditSnapshot;
import com.qaryati.dataquality.api.EconomicActivityAuditSnapshot;
import com.qaryati.dataquality.api.CommunityFacilityAuditSnapshot;
import com.qaryati.dataquality.api.VillageAuditSnapshot;
import com.qaryati.dataquality.api.HeritageVerificationAction;
import com.qaryati.dataquality.api.HeritageVerificationAuditSnapshot;
import com.qaryati.dataquality.api.PopulationVerificationAction;
import com.qaryati.dataquality.api.PopulationVerificationAuditSnapshot;
import com.qaryati.dataquality.api.VillageVerificationAction;
import com.qaryati.dataquality.api.VillageVerificationAuditSnapshot;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AuditWriterService implements AuditWriter {
    @Override @Transactional
    public void recordVillageHistoryVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        recordVerification("VILLAGE_HISTORY", id, action, before, after, reason);
    }

    @Override @Transactional
    public void recordHistoricalEventVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        recordVerification("HISTORICAL_EVENT", id, action, before, after, reason);
    }

    @Override @Transactional
    public void recordHeritageSiteVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        recordVerification("HERITAGE_SITE", id, action, before, after, reason);
    }

    @Override @Transactional
    public void recordCulturalHeritageVerification(Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        recordVerification("CULTURAL_HERITAGE", id, action, before, after, reason);
    }

    private void recordVerification(String type, Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        if (action == null || before == null || after == null
                || !before.villageId().equals(after.villageId()) || !before.sourceIds().equals(after.sourceIds()))
            throw new IllegalArgumentException("Invalid verification audit state");
        boolean verify = action == HeritageVerificationAction.VERIFY;
        if (verify ? !before.verificationStatus().equals("DRAFT") || !after.verificationStatus().equals("VERIFIED")
                || after.sourceIds().isEmpty() || after.sourceIds().stream().anyMatch(sourceId -> sourceId <= 0)
                : before.verificationStatus().equals("DRAFT") || !after.verificationStatus().equals("DRAFT")
                || reason == null || reason.isBlank())
            throw new IllegalArgumentException("Invalid verification audit transition");
        auditLogService.record(type, id, verify ? "VERIFY" : "UPDATE", verificationSnapshot(before),
                verificationSnapshot(after), verify ? "Heritage record verified" : reason);
    }

    private Map<String, Object> verificationSnapshot(HeritageVerificationAuditSnapshot value) {
        return Map.of("villageId", value.villageId(), "verificationStatus", value.verificationStatus(),
                "sourceIds", value.sourceIds(), "reviewedContentHash", value.reviewedContentHash());
    }

    @Override @Transactional
    public void recordCulturalHeritage(Long culturalHeritageId, AuditAction action,
            com.qaryati.dataquality.api.CulturalHeritageAuditSnapshot before,
            com.qaryati.dataquality.api.CulturalHeritageAuditSnapshot after) {
        if (action == null || switch (action) {
            case CREATE -> before != null || after == null;
            case UPDATE -> before == null || after == null;
            case DELETE -> before == null || after != null;
        }) throw new IllegalArgumentException("Invalid cultural heritage audit state");
        auditLogService.record("CULTURAL_HERITAGE", culturalHeritageId, action.name(), culturalSnapshot(before),
                culturalSnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> culturalSnapshot(com.qaryati.dataquality.api.CulturalHeritageAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("name", value.name());
        data.put("heritageType", value.heritageType());
        data.put("description", value.description());
        data.put("sourceIds", value.sourceIds());
        data.put("verificationStatus", value.verificationStatus());
        return data;
    }
    @Override @Transactional
    public void recordVillageHistory(Long historyId, AuditAction action,
            com.qaryati.dataquality.api.VillageHistoryAuditSnapshot before,
            com.qaryati.dataquality.api.VillageHistoryAuditSnapshot after) {
        if (action == null || switch (action) {
            case CREATE -> before != null || after == null;
            case UPDATE -> before == null || after == null;
            case DELETE -> before == null || after != null;
        }) throw new IllegalArgumentException("Invalid history audit state");
        auditLogService.record("VILLAGE_HISTORY", historyId, action.name(), historySnapshot(before),
                historySnapshot(after), "Domain record " + action.name());
    }
    private Map<String, Object> historySnapshot(com.qaryati.dataquality.api.VillageHistoryAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("overview", value.overview());
        data.put("sourceIds", value.sourceIds());
        data.put("verificationStatus", value.verificationStatus());
        return data;
    }

    private final AuditLogService auditLogService;

    public AuditWriterService(AuditLogService auditLogService) { this.auditLogService = auditLogService; }

    @Override @Transactional
    public void recordHeritageSite(Long siteId, AuditAction action,
            HeritageSiteAuditSnapshot before, HeritageSiteAuditSnapshot after) {
        if (action == null || switch (action) {
            case CREATE -> before != null || after == null;
            case UPDATE -> before == null || after == null;
            case DELETE -> before == null || after != null;
        }) throw new IllegalArgumentException("Invalid site audit before/after state");
        auditLogService.record("HERITAGE_SITE", siteId, action.name(), siteSnapshot(before),
                siteSnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> siteSnapshot(HeritageSiteAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("name", value.name());
        data.put("siteType", value.siteType());
        if (value.description() != null) data.put("description", value.description());
        if (value.latitude() != null) data.put("latitude", value.latitude());
        if (value.longitude() != null) data.put("longitude", value.longitude());
        if (value.conditionNotes() != null) data.put("conditionNotes", value.conditionNotes());
        data.put("sourceIds", value.sourceIds());
        data.put("verificationStatus", value.verificationStatus());
        return data;
    }

    @Override
    @Transactional
    public void recordHistoricalEvent(Long eventId, AuditAction action,
            HistoricalEventAuditSnapshot before, HistoricalEventAuditSnapshot after) {
        if (action == null || switch (action) {
            case CREATE -> before != null || after == null;
            case UPDATE -> before == null || after == null;
            case DELETE -> before == null || after != null;
        }) throw new IllegalArgumentException("Invalid event audit before/after state");
        auditLogService.record("HISTORICAL_EVENT", eventId, action.name(), eventSnapshot(before),
                eventSnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> eventSnapshot(HistoricalEventAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("title", value.title());
        if (value.eventDate() != null) data.put("eventDate", value.eventDate().toString());
        if (value.yearFrom() != null) data.put("yearFrom", value.yearFrom());
        if (value.yearTo() != null) data.put("yearTo", value.yearTo());
        data.put("datePrecision", value.datePrecision());
        data.put("sourceIds", value.sourceIds());
        if (value.verificationStatus() != null) data.put("verificationStatus", value.verificationStatus());
        return data;
    }

    @Override @Transactional
    public void recordAgriculturalProduct(Long productId, AuditAction action,
            AgriculturalProductAuditSnapshot before, AgriculturalProductAuditSnapshot after) {
        requireCrudState(action, before, after, "agricultural product");
        auditLogService.record("AGRICULTURAL_PRODUCT", productId, action.name(), productSnapshot(before),
                productSnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> productSnapshot(AgriculturalProductAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nameAr", value.nameAr());
        if (value.nameEn() != null) data.put("nameEn", value.nameEn());
        data.put("productType", value.productType());
        return data;
    }

    @Override @Transactional
    public void recordVillageAgriculture(Long relationId, AuditAction action,
            VillageAgricultureAuditSnapshot before, VillageAgricultureAuditSnapshot after) {
        requireCrudState(action, before, after, "village agriculture");
        auditLogService.record("VILLAGE_AGRICULTURE", relationId, action.name(), relationSnapshot(before),
                relationSnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> relationSnapshot(VillageAgricultureAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("productId", value.productId());
        if (value.importance() != null) data.put("importance", value.importance());
        return data;
    }

    @Override @Transactional
    public void recordEconomicActivity(Long activityId, AuditAction action,
            EconomicActivityAuditSnapshot before, EconomicActivityAuditSnapshot after) {
        requireCrudState(action, before, after, "economic activity");
        auditLogService.record("ECONOMIC_ACTIVITY", activityId, action.name(), activitySnapshot(before),
                activitySnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> activitySnapshot(EconomicActivityAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("name", value.name());
        data.put("activityType", value.activityType());
        return data;
    }

    @Override @Transactional
    public void recordCommunityFacility(Long facilityId, AuditAction action,
            CommunityFacilityAuditSnapshot before, CommunityFacilityAuditSnapshot after) {
        requireCrudState(action, before, after, "community facility");
        auditLogService.record("COMMUNITY_FACILITY", facilityId, action.name(), facilitySnapshot(before),
                facilitySnapshot(after), "Domain record " + action.name());
    }

    private Map<String, Object> facilitySnapshot(CommunityFacilityAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("name", value.name());
        data.put("facilityType", value.facilityType());
        if (value.latitude() != null) {
            data.put("latitude", value.latitude());
            data.put("longitude", value.longitude());
        }
        return data;
    }

    @Override @Transactional
    public void recordVillage(Long villageId, AuditAction action,
            VillageAuditSnapshot before, VillageAuditSnapshot after) {
        requireCrudState(action, before, after, "village");
        String reason = action == AuditAction.DELETE
                ? "Village archived (soft delete)"
                : "Domain record " + action.name();
        auditLogService.record("VILLAGE", villageId, action.name(), villageSnapshot(before),
                villageSnapshot(after), reason);
    }

    @Override @Transactional
    public void recordVillageVerification(Long villageId, VillageVerificationAction action,
            VillageVerificationAuditSnapshot before, VillageVerificationAuditSnapshot after, String reason) {
        if (villageId == null || villageId <= 0 || action == null || before == null || after == null
                || before.archived() || after.archived() || !before.sourceIds().equals(after.sourceIds()))
            throw new IllegalArgumentException("Invalid village verification audit state");
        boolean verify = action == VillageVerificationAction.VERIFY;
        if (verify ? !before.status().equals("DRAFT") || !after.status().equals("VERIFIED")
                || after.sourceIds().isEmpty() || after.sourceIds().stream().anyMatch(sourceId -> sourceId <= 0)
                : before.status().equals("DRAFT") || !after.status().equals("DRAFT")
                || reason == null || reason.isBlank())
            throw new IllegalArgumentException("Invalid village verification audit transition");
        auditLogService.record("VILLAGE", villageId, verify ? "VERIFY" : "UPDATE", villageVerificationSnapshot(before),
                villageVerificationSnapshot(after), verify ? "Village verified" : reason);
    }

    @Override @Transactional
    public void recordPopulationVerification(Long recordId, PopulationVerificationAction action,
            PopulationVerificationAuditSnapshot before, PopulationVerificationAuditSnapshot after, String reason) {
        if (recordId == null || recordId <= 0 || action == null || before == null || after == null
                || !before.villageId().equals(after.villageId()) || !before.sourceId().equals(after.sourceId()))
            throw new IllegalArgumentException("Invalid population verification audit state");
        boolean verify = action == PopulationVerificationAction.VERIFY;
        if (verify ? !before.status().equals("DRAFT") || !after.status().equals("VERIFIED") || after.sourceId() <= 0
                : before.status().equals("DRAFT") || !after.status().equals("DRAFT") || reason == null || reason.isBlank())
            throw new IllegalArgumentException("Invalid population verification audit transition");
        auditLogService.record("POPULATION_RECORD", recordId, verify ? "VERIFY" : "UPDATE",
                populationVerificationSnapshot(before), populationVerificationSnapshot(after),
                verify ? "Population record verified" : reason);
    }

    private Map<String, Object> populationVerificationSnapshot(PopulationVerificationAuditSnapshot value) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("villageId", value.villageId());
        data.put("sourceId", value.sourceId());
        data.put("verificationStatus", value.status());
        data.put("reviewedContentHash", value.reviewedContentHash());
        return data;
    }

    private Map<String, Object> villageVerificationSnapshot(VillageVerificationAuditSnapshot value) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", value.status());
        data.put("archived", value.archived());
        data.put("sourceIds", value.sourceIds());
        data.put("reviewedContentHash", value.reviewedContentHash());
        return data;
    }

    private Map<String, Object> villageSnapshot(VillageAuditSnapshot value) {
        if (value == null) return null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("governorateId", value.governorateId());
        if (value.localAuthorityId() != null) data.put("localAuthorityId", value.localAuthorityId());
        data.put("nameAr", value.nameAr());
        if (value.nameEn() != null) data.put("nameEn", value.nameEn());
        if (value.latitude() != null) {
            data.put("latitude", value.latitude());
            data.put("longitude", value.longitude());
        }
        if (value.elevationM() != null) data.put("elevationM", value.elevationM());
        if (value.areaKm2() != null) data.put("areaKm2", value.areaKm2());
        data.put("status", value.status());
        return data;
    }

    private static void requireCrudState(AuditAction action, Object before, Object after, String type) {
        if (action == null || switch (action) {
            case CREATE -> before != null || after == null;
            case UPDATE -> before == null || after == null;
            case DELETE -> before == null || after != null;
        }) throw new IllegalArgumentException("Invalid " + type + " audit state");
    }

    @Override
    @Transactional
    public void record(String entityType, Long entityId, AuditAction action,
                       AuditSnapshot before, AuditSnapshot after) {
        if (entityType == null || !entityType.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException("Audit entity type must be an uppercase identifier");
        }
        if (action == null) { throw new IllegalArgumentException("Audit action is required"); }
        auditLogService.record(entityType, entityId, action.name(), snapshot(before), snapshot(after),
                "Domain record " + action.name());
    }

    private Map<String, Object> snapshot(AuditSnapshot snapshot) {
        if (snapshot == null) { return null; }
        Map<String, Object> data = new LinkedHashMap<>();
        if (snapshot.villageId() != null) { data.put("villageId", snapshot.villageId()); }
        if (snapshot.sourceId() != null) { data.put("sourceId", snapshot.sourceId()); }
        if (snapshot.referenceYear() != null) { data.put("referenceYear", snapshot.referenceYear()); }
        if (snapshot.populationCount() != null) { data.put("populationCount", snapshot.populationCount()); }
        return data;
    }
}
