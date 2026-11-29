package com.qaryati.dataquality.service;

import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.dataquality.api.VillageVerificationAction;
import com.qaryati.dataquality.api.VillageVerificationSupport;
import com.qaryati.dataquality.dto.CreateVerificationRequest;
import com.qaryati.dataquality.entity.VillageSource;
import com.qaryati.dataquality.enums.DataConflictStatus;
import com.qaryati.dataquality.enums.VerificationDecision;
import com.qaryati.dataquality.repository.DataConflictRepository;
import com.qaryati.dataquality.repository.VillageSourceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Joins the caller's transaction; the Village module owns authorization and the village row lock. */
@Service
public class VillageVerificationSupportService implements VillageVerificationSupport {
    static final String CANONICAL_VERIFY_REASON = "Canonical village verification";
    private static final Set<DataConflictStatus> UNRESOLVED = Set.of(DataConflictStatus.OPEN, DataConflictStatus.IN_REVIEW);

    private final VillageSourceRepository links;
    private final DataConflictRepository conflicts;
    private final VerificationRecordService verifications;

    public VillageVerificationSupportService(VillageSourceRepository links, DataConflictRepository conflicts,
            VerificationRecordService verifications) {
        this.links = links;
        this.conflicts = conflicts;
        this.verifications = verifications;
    }

    @Override
    @Transactional(readOnly = true)
    public List<VillageSourceLink> sourceLinks(Long villageId) {
        validId(villageId);
        return links.findByIdVillageId(villageId).stream()
                .sorted(Comparator.comparing(VillageSource::getSourceId))
                .map(link -> new VillageSourceLink(link.getSourceId(), link.getClaimNote()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasUnresolvedConflicts(Long villageId) {
        validId(villageId);
        return conflicts.existsByEntityTypeAndEntityIdAndStatusIn("VILLAGE", villageId, UNRESOLVED);
    }

    @Override
    @Transactional
    public void recordCanonicalDecision(Long villageId, VillageVerificationAction action, String reason) {
        validId(villageId);
        if (action == null) throw new IllegalArgumentException("Verification action is required");
        boolean verify = action == VillageVerificationAction.VERIFY;
        if (!verify && (reason == null || reason.isBlank()))
            throw new IllegalArgumentException("Reopen reason is required");
        // Reuses the existing ADMIN-only decision path (reviewer lookup, enabled check and audit).
        verifications.createVerification(new CreateVerificationRequest("VILLAGE", villageId,
                verify ? VerificationDecision.VERIFIED : VerificationDecision.NEEDS_REVISION,
                verify ? CANONICAL_VERIFY_REASON : reason));
    }

    private static void validId(Long villageId) {
        if (villageId == null || villageId <= 0) throw new IllegalArgumentException("Village ID must be positive");
    }
}
