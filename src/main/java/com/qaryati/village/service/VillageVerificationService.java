package com.qaryati.village.service;

import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.SourceLookup;
import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.dataquality.api.VillageVerificationAction;
import com.qaryati.dataquality.api.VillageVerificationAuditSnapshot;
import com.qaryati.dataquality.api.VillageVerificationSupport;
import com.qaryati.village.dto.ReopenVillageRequest;
import com.qaryati.village.dto.VerifyVillageRequest;
import com.qaryati.village.dto.VillageReviewResponse;
import com.qaryati.village.dto.VillageReviewResponse.VillageReviewSourceResponse;
import com.qaryati.village.entity.Village;
import com.qaryati.village.entity.VillageName;
import com.qaryati.village.entity.VillageRelation;
import com.qaryati.village.entity.VillageStatus;
import com.qaryati.village.mapper.VillageMapper;
import com.qaryati.village.mapper.VillageNameMapper;
import com.qaryati.village.mapper.VillageRelationMapper;
import com.qaryati.village.repository.VillageNameRepository;
import com.qaryati.village.repository.VillageRelationRepository;
import com.qaryati.village.repository.VillageRepository;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Canonical ADMIN-only village lifecycle: DRAFT to VERIFIED, and non-DRAFT back to DRAFT.
 * Every mutation takes the village row lock first (the same lock used by village edits, names,
 * relations, archive, source linking and conflict creation), then recomputes the review token
 * from the locked state. The status change, its audit entry and the matching verification record
 * share one transaction; any failure rolls all of them back.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class VillageVerificationService {
    private record Content(Village village, List<VillageName> names, List<VillageRelation> relations,
            List<VillageSourceLink> links) {
        String token() { return VillageReviewTokens.of(village, names, relations, links); }
        List<Long> sourceIds() { return links.stream().map(VillageSourceLink::sourceId).distinct().sorted().toList(); }
    }

    private final VillageRepository villages;
    private final VillageNameRepository names;
    private final VillageRelationRepository relations;
    private final VillageMapper mapper;
    private final VillageNameMapper nameMapper;
    private final VillageRelationMapper relationMapper;
    private final VillageVerificationSupport support;
    private final SourceLookup sources;
    private final AuditWriter audits;
    private final Validator validator;

    public VillageVerificationService(VillageRepository villages, VillageNameRepository names,
            VillageRelationRepository relations, VillageMapper mapper, VillageNameMapper nameMapper,
            VillageRelationMapper relationMapper, VillageVerificationSupport support, SourceLookup sources,
            AuditWriter audits, Validator validator) {
        this.villages = villages; this.names = names; this.relations = relations; this.mapper = mapper;
        this.nameMapper = nameMapper; this.relationMapper = relationMapper; this.support = support;
        this.sources = sources; this.audits = audits; this.validator = validator;
    }

    /** One read snapshot binds the returned content to the returned token. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VillageReviewResponse review(Long id) {
        authorize(); validId(id);
        var village = villages.findById(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Village not found"));
        return response(content(village));
    }

    @Transactional
    public VillageReviewResponse verify(Long id, VerifyVillageRequest request) {
        authorize(); validId(id); validate(request);
        var content = content(lock(id));
        String beforeToken = requireCurrentToken(content, request.reviewToken());
        Village village = content.village();
        if (village.getArchivedAt() != null) throw conflict("Archived villages cannot be verified");
        if (village.getStatus() != VillageStatus.DRAFT) throw conflict("Only DRAFT villages may be verified");
        publicationReady(village);
        List<Long> ids = content.sourceIds();
        if (ids.isEmpty() || ids.stream().anyMatch(value -> value <= 0))
            throw conflict("At least one valid linked source is required for verification");
        try { ids.forEach(sources::requireExists); }
        catch (NoSuchElementException | IllegalArgumentException failure) {
            throw conflict("Linked sources must exist and have valid IDs");
        }
        if (support.hasUnresolvedConflicts(id))
            throw conflict("Open or in-review data conflicts must be resolved before verification");
        var before = snapshot(village, ids, beforeToken);
        village.setStatus(VillageStatus.VERIFIED);
        village.setUpdatedAt(Instant.now());
        villages.saveAndFlush(village);
        audits.recordVillageVerification(id, VillageVerificationAction.VERIFY, before,
                snapshot(village, ids, content.token()), null);
        support.recordCanonicalDecision(id, VillageVerificationAction.VERIFY, null);
        return response(content);
    }

    @Transactional
    public VillageReviewResponse reopen(Long id, ReopenVillageRequest request) {
        authorize(); validId(id); validate(request);
        var content = content(lock(id));
        String beforeToken = requireCurrentToken(content, request.reviewToken());
        Village village = content.village();
        if (village.getArchivedAt() != null) throw conflict("Archived villages cannot be reopened");
        if (village.getStatus() == null || village.getStatus() == VillageStatus.DRAFT)
            throw conflict("Only non-DRAFT villages may be reopened");
        // Withdrawal intentionally does not depend on source existence or conflict state.
        List<Long> ids = content.sourceIds();
        var before = snapshot(village, ids, beforeToken);
        village.setStatus(VillageStatus.DRAFT);
        village.setUpdatedAt(Instant.now());
        villages.saveAndFlush(village);
        audits.recordVillageVerification(id, VillageVerificationAction.REOPEN, before,
                snapshot(village, ids, content.token()), request.reason());
        support.recordCanonicalDecision(id, VillageVerificationAction.REOPEN, request.reason());
        return response(content);
    }

    private void authorize() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken)
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        if (auth.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())))
            throw new AccessDeniedException("ADMIN permission required");
    }

    private void validId(Long id) {
        if (id == null || id <= 0) throw error(HttpStatus.BAD_REQUEST, "Invalid ID");
    }

    private void validate(Object request) {
        if (request == null || !validator.validate(request).isEmpty())
            throw error(HttpStatus.BAD_REQUEST, "Invalid village verification request");
    }

    private Village lock(Long id) {
        return villages.findByIdForUpdate(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Village not found"));
    }

    private Content content(Village village) {
        Long id = village.getId();
        return new Content(village, names.findByVillageIdOrderByIdAsc(id), relations.findByVillageIdOrderByIdAsc(id),
                support.sourceLinks(id));
    }

    private String requireCurrentToken(Content content, String supplied) {
        String current = content.token();
        if (!MessageDigest.isEqual(current.getBytes(StandardCharsets.US_ASCII), supplied.getBytes(StandardCharsets.US_ASCII)))
            throw conflict("Review token is stale; reload the village before reviewing again");
        return current;
    }

    private void publicationReady(Village village) {
        boolean ready = village.getGovernorate() != null
                && nonblank(village.getNameAr()) && village.getNameAr().length() <= 180
                && (village.getNameEn() == null || village.getNameEn().length() <= 180)
                && nonblank(village.getLocationDescription())
                && (village.getLatitude() == null) == (village.getLongitude() == null);
        if (!ready) throw conflict("Village is not ready for publication");
    }

    private static boolean nonblank(String value) { return value != null && !value.isBlank(); }

    private VillageVerificationAuditSnapshot snapshot(Village village, List<Long> ids, String hash) {
        return new VillageVerificationAuditSnapshot(village.getStatus().name(), village.getArchivedAt() != null, ids, hash);
    }

    private VillageReviewResponse response(Content content) {
        return new VillageReviewResponse(mapper.toResponse(content.village()),
                content.names().stream().map(nameMapper::toResponse).toList(),
                content.relations().stream().map(relationMapper::toResponse).toList(),
                content.links().stream().map(link -> new VillageReviewSourceResponse(link.sourceId(), link.claimNote())).toList(),
                content.token());
    }

    private ResponseStatusException conflict(String message) { return error(HttpStatus.CONFLICT, message); }
    private ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
