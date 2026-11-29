
package com.qaryati.dataquality.service;

import com.qaryati.dataquality.entity.VillageSource;
import com.qaryati.dataquality.entity.VillageSourceId;
import com.qaryati.dataquality.repository.SourceRepository;
import com.qaryati.dataquality.repository.VillageExistsRepository;
import com.qaryati.dataquality.repository.VillageSourceRepository;

import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@Service
@PreAuthorize("hasAnyRole('VIEWER', 'EDITOR', 'ADMIN')")
public class VillageSourceService {

    private final VillageSourceRepository villageSourceRepository;
    private final SourceRepository sourceRepository;
    private final VillageExistsRepository villageExistsRepository;
    private final AuditLogService auditLogService;

    public VillageSourceService(
            VillageSourceRepository villageSourceRepository,
            SourceRepository sourceRepository,
            VillageExistsRepository villageExistsRepository,
            AuditLogService auditLogService
    ) {
        this.villageSourceRepository = villageSourceRepository;
        this.sourceRepository = sourceRepository;
        this.villageExistsRepository = villageExistsRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<VillageSource> getSourcesForVillage(Long villageId) {
        if (villageId == null || villageId <= 0) {
            throw new IllegalArgumentException("Village ID must be positive");
        }
        return villageSourceRepository.findByIdVillageId(villageId);
    }

    @Transactional(readOnly = true)
    public List<VillageSource> getVillagesForSource(Long sourceId) {
        if (sourceId == null || sourceId <= 0) {
            throw new IllegalArgumentException("Source ID must be positive");
        }
        return villageSourceRepository.findByIdSourceId(sourceId);
    }

    @Transactional(readOnly = true)
    public VillageSource getVillageSource(
            Long villageId,
            Long sourceId
    ) {
        VillageSourceId id = new VillageSourceId(
                villageId,
                sourceId
        );

        return villageSourceRepository.findById(id)
                .orElseThrow(() ->
                        new NoSuchElementException(
                                "Village-source link not found"
                        )
                );
    }

    @Transactional
    @PreAuthorize("hasAnyRole('EDITOR', 'ADMIN')")
    public VillageSource linkSourceToVillage(
            Long villageId,
            Long sourceId,
            String claimNote
    ) {

        if (villageId == null || sourceId == null
                || villageId <= 0 || sourceId <= 0) {
            throw new IllegalArgumentException(
                    "Village ID and Source ID must be positive"
            );
        }

        // Same village row lock as Village edits and canonical verification: a link cannot be
        // added to a VERIFIED/archived village or slip in between review and approval.
        var village = villageExistsRepository.lockForUpdate(villageId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Village not found: " + villageId
                ));
        if (!village.editableDraft()) {
            throw new IllegalStateException(
                    "Sources can only be linked to unarchived DRAFT villages"
            );
        }

        if (!sourceRepository.existsById(sourceId)) {
            throw new NoSuchElementException(
                    "Source not found: " + sourceId
            );
        }

        VillageSourceId id = new VillageSourceId(
                villageId,
                sourceId
        );

        if (villageSourceRepository.existsById(id)) {
            throw new IllegalStateException(
                    "Source is already linked to this village"
            );
        }

        VillageSource link = new VillageSource(
                villageId,
                sourceId,
                claimNote
        );

        // The precheck is advisory. The primary key arbitrates concurrent inserts;
        // never merge an assigned composite ID, which could overwrite citation notes.
        if (villageSourceRepository.insertIfAbsent(villageId, sourceId, claimNote) == 0) {
            throw new IllegalStateException(
                    "Source is already linked to this village"
            );
        }

        Map<String, Object> afterData = new LinkedHashMap<>();
        afterData.put("villageId", villageId);
        afterData.put("sourceId", sourceId);

        auditLogService.record(
                "VILLAGE_SOURCE",
                villageId,
                "CREATE",
                null,
                afterData,
                "Source linked to village"
        );

        return link;
    }
}
