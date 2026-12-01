package com.qaryati.population.service;

import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.PopulationVerificationAction;
import com.qaryati.dataquality.api.PopulationVerificationAuditSnapshot;
import com.qaryati.dataquality.api.SourceLookup;
import com.qaryati.population.dto.PopulationReviewResponse;
import com.qaryati.population.dto.ReopenPopulationRequest;
import com.qaryati.population.dto.VerifyPopulationRequest;
import com.qaryati.population.entity.Methodology;
import com.qaryati.population.entity.PopulationRecord;
import com.qaryati.population.entity.VerificationStatus;
import com.qaryati.population.mapper.PopulationRecordMapper;
import com.qaryati.population.repository.PopulationRecordRepository;
import com.qaryati.village.api.VillageLookupApi;
import com.qaryati.village.api.VillageLookupStatus;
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
import java.util.NoSuchElementException;

/**
 * Canonical ADMIN-only population lifecycle: DRAFT to VERIFIED, and non-DRAFT back to DRAFT.
 * Each mutation locks the population row (the same lock as update/delete), recomputes the review
 * token from the locked state, then transitions and audits in one transaction. Parent eligibility
 * is a point-in-time check through the read-only Village lookup; public reads re-check it.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class PopulationVerificationService {
    /** Team policy: ESTIMATE records must describe their method before approval. */
    static final boolean ESTIMATE_REQUIRES_METHOD_NOTE = true;

    private final PopulationRecordRepository repository;
    private final PopulationRecordMapper mapper;
    private final VillageLookupApi villages;
    private final SourceLookup sources;
    private final AuditWriter audits;
    private final Validator validator;

    public PopulationVerificationService(PopulationRecordRepository repository, PopulationRecordMapper mapper,
            VillageLookupApi villages, SourceLookup sources, AuditWriter audits, Validator validator) {
        this.repository = repository; this.mapper = mapper; this.villages = villages;
        this.sources = sources; this.audits = audits; this.validator = validator;
    }

    /** One read snapshot binds the returned record to the returned token. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PopulationReviewResponse review(Long id) {
        authorize(); validId(id);
        var record = repository.findById(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Population record not found"));
        return response(record);
    }

    @Transactional
    public PopulationReviewResponse verify(Long id, VerifyPopulationRequest request) {
        authorize(); validId(id); validate(request);
        var record = lock(id);
        String beforeToken = requireCurrentToken(record, request.reviewToken());
        if (record.getVerificationStatus() != VerificationStatus.DRAFT)
            throw conflict("Only DRAFT population records may be verified");
        var village = villages.findById(record.getVillageId());
        if (village.isEmpty() || village.get().archived() || village.get().status() != VillageLookupStatus.VERIFIED)
            throw conflict("Parent village must be unarchived and VERIFIED");
        if (record.getSourceId() == null || record.getSourceId() <= 0)
            throw conflict("A valid existing source is required for verification");
        try { sources.requireExists(record.getSourceId()); }
        catch (NoSuchElementException | IllegalArgumentException failure) {
            throw conflict("A valid existing source is required for verification");
        }
        observationReady(record);
        var before = snapshot(record, beforeToken);
        record.verifyDraft();
        repository.saveAndFlush(record);
        audits.recordPopulationVerification(id, PopulationVerificationAction.VERIFY, before,
                snapshot(record, PopulationReviewTokens.of(record)), null);
        return response(record);
    }

    @Transactional
    public PopulationReviewResponse reopen(Long id, ReopenPopulationRequest request) {
        authorize(); validId(id); validate(request);
        var record = lock(id);
        String beforeToken = requireCurrentToken(record, request.reviewToken());
        if (record.getVerificationStatus() == null || record.getVerificationStatus() == VerificationStatus.DRAFT)
            throw conflict("Only non-DRAFT population records may be reopened");
        // Withdrawal intentionally does not depend on parent eligibility or source state.
        var before = snapshot(record, beforeToken);
        record.reopenForRevision();
        repository.saveAndFlush(record);
        audits.recordPopulationVerification(id, PopulationVerificationAction.REOPEN, before,
                snapshot(record, PopulationReviewTokens.of(record)), request.reason());
        return response(record);
    }

    /** Mirrors the persisted CHECK constraints and request rules; no additional domain limits. */
    private void observationReady(PopulationRecord record) {
        Integer year = record.getReferenceYear();
        boolean ready = year != null && year >= 1800 && year <= 2200
                && (record.getReferenceDate() == null || record.getReferenceDate().getYear() == year)
                && record.getPopulationCount() != null && record.getPopulationCount() >= 0
                && record.getMethodology() != null;
        if (!ready) throw conflict("Population record is not ready for publication");
        if (ESTIMATE_REQUIRES_METHOD_NOTE && record.getMethodology() == Methodology.ESTIMATE
                && (record.getNotes() == null || record.getNotes().isBlank()))
            throw conflict("ESTIMATE records require a methodology note before verification");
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
            throw error(HttpStatus.BAD_REQUEST, "Invalid population verification request");
    }

    private PopulationRecord lock(Long id) {
        return repository.findByIdForUpdate(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Population record not found"));
    }

    private String requireCurrentToken(PopulationRecord record, String supplied) {
        String current = PopulationReviewTokens.of(record);
        if (!MessageDigest.isEqual(current.getBytes(StandardCharsets.US_ASCII), supplied.getBytes(StandardCharsets.US_ASCII)))
            throw conflict("Review token is stale; reload the population record before reviewing again");
        return current;
    }

    private PopulationVerificationAuditSnapshot snapshot(PopulationRecord record, String hash) {
        return new PopulationVerificationAuditSnapshot(record.getVillageId(), record.getSourceId(),
                record.getVerificationStatus().name(), hash);
    }

    private PopulationReviewResponse response(PopulationRecord record) {
        return new PopulationReviewResponse(mapper.toResponse(record), PopulationReviewTokens.of(record));
    }

    private ResponseStatusException conflict(String message) { return error(HttpStatus.CONFLICT, message); }
    private ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
