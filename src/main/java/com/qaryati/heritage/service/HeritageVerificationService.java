package com.qaryati.heritage.service;

import com.qaryati.dataquality.api.*;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.village.api.*;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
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

/** Owning lifecycle service; no dependency on Data Quality internals or verification-record semantics. */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class HeritageVerificationService {
    private final VillageHistoryRepository histories;
    private final HistoricalEventRepository events;
    private final HeritageSiteRepository sites;
    private final CulturalHeritageRepository culture;
    private final VillageHistorySourceLinks historyLinks;
    private final EventSourceLinks eventLinks;
    private final HeritageSiteSourceLinks siteLinks;
    private final CulturalHeritageSourceLinks cultureLinks;
    private final VillageLookupApi villages;
    private final SourceLookup sources;
    private final AuditWriter audits;
    private final Validator validator;

    public HeritageVerificationService(VillageHistoryRepository histories, HistoricalEventRepository events,
            HeritageSiteRepository sites, CulturalHeritageRepository culture, VillageHistorySourceLinks historyLinks,
            EventSourceLinks eventLinks, HeritageSiteSourceLinks siteLinks, CulturalHeritageSourceLinks cultureLinks,
            VillageLookupApi villages, SourceLookup sources, AuditWriter audits, Validator validator) {
        this.histories = histories; this.events = events; this.sites = sites; this.culture = culture;
        this.historyLinks = historyLinks; this.eventLinks = eventLinks; this.siteLinks = siteLinks;
        this.cultureLinks = cultureLinks; this.villages = villages; this.sources = sources;
        this.audits = audits; this.validator = validator;
    }

    /** One read snapshot binds the protected content and source IDs to the returned token. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HeritageReviewResponse<?> review(HeritageVerificationTarget target, Long id) {
        authorize(); validId(id);
        var record = find(target, id, false);
        var ids = sourceIds(target, id);
        return response(record, ids);
    }

    @Transactional
    public HeritageReviewResponse<?> verify(HeritageVerificationTarget target, Long id, VerifyHeritageRequest request) {
        authorize(); validId(id); validateRequest(request);
        var record = find(target, id, true);
        var ids = sourceIds(target, id);
        String beforeToken = requireCurrentToken(record, ids, request.reviewToken());
        if (record.getVerificationStatus() != VerificationStatus.DRAFT)
            throw conflict("Only DRAFT records may be verified");
        var village = villages.findById(record.getVillageId())
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Village not found"));
        if (village.archived() || village.status() != VillageLookupStatus.VERIFIED)
            throw conflict("Village must be unarchived and VERIFIED");
        if (ids.isEmpty() || ids.stream().anyMatch(value -> value <= 0))
            throw conflict("At least one valid linked source is required for verification");
        try { ids.forEach(sources::requireExists); }
        catch (NoSuchElementException | IllegalArgumentException failure) {
            throw conflict("Linked sources must exist and have valid IDs");
        }
        publicationReady(record);
        var before = snapshot(record, ids, beforeToken);
        record.verifyDraft();
        save(record);
        var after = snapshot(record, ids, HeritageReviewTokens.of(record, ids));
        audit(target, id, HeritageVerificationAction.VERIFY, before, after, null);
        return response(record, ids);
    }

    @Transactional
    public HeritageReviewResponse<?> reopen(HeritageVerificationTarget target, Long id, ReopenHeritageRequest request) {
        authorize(); validId(id); validateRequest(request);
        var record = find(target, id, true);
        var ids = sourceIds(target, id);
        String beforeToken = requireCurrentToken(record, ids, request.reviewToken());
        if (record.getVerificationStatus() == null || record.getVerificationStatus() == VerificationStatus.DRAFT)
            throw conflict("Only non-draft records may be reopened");
        // Withdrawal/recovery intentionally does not depend on parent eligibility or source existence.
        var before = snapshot(record, ids, beforeToken);
        record.reopenForRevision();
        save(record);
        var after = snapshot(record, ids, HeritageReviewTokens.of(record, ids));
        audit(target, id, HeritageVerificationAction.REOPEN, before, after, request.reason());
        return response(record, ids);
    }

    private void authorize() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken)
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        if (auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN")))
            throw new AccessDeniedException("ADMIN permission required");
    }

    private void validId(Long id) {
        if (id == null || id <= 0) throw error(HttpStatus.BAD_REQUEST, "Invalid ID");
    }

    private void validateRequest(Object request) {
        if (request == null || !validator.validate(request).isEmpty())
            throw error(HttpStatus.BAD_REQUEST, "Invalid Heritage verification request");
    }

    private VerifiableHeritage find(HeritageVerificationTarget target, Long id, boolean lock) {
        if (target == null) throw error(HttpStatus.BAD_REQUEST, "Invalid verification target");
        Optional<? extends VerifiableHeritage> result = switch (target) {
            case VILLAGE_HISTORY -> lock ? histories.findByIdForUpdate(id) : histories.findById(id);
            case HISTORICAL_EVENT -> lock ? events.findByIdForUpdate(id) : events.findById(id);
            case HERITAGE_SITE -> lock ? sites.findByIdForUpdate(id) : sites.findById(id);
            case CULTURAL_HERITAGE -> lock ? culture.findByIdForUpdate(id) : culture.findById(id);
        };
        return result.orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Heritage record not found"));
    }

    private List<Long> sourceIds(HeritageVerificationTarget target, Long id) {
        try {
            List<Long> ids = switch (target) {
                case VILLAGE_HISTORY -> historyLinks.sourceIds(id);
                case HISTORICAL_EVENT -> eventLinks.sourceIds(id);
                case HERITAGE_SITE -> siteLinks.sourceIds(id);
                case CULTURAL_HERITAGE -> cultureLinks.sourceIds(id);
            };
            // Persisted legacy IDs remain reviewable/reopenable for repair; only approval requires positive IDs.
            if (ids == null || ids.stream().anyMatch(value -> value == null))
                throw conflict("Invalid persisted source associations");
            return ids.stream().distinct().sorted().toList();
        } catch (NoSuchElementException failure) {
            throw error(HttpStatus.NOT_FOUND, "Heritage record not found");
        }
    }

    private String requireCurrentToken(VerifiableHeritage record, List<Long> ids, String supplied) {
        String current = HeritageReviewTokens.of(record, ids);
        if (!MessageDigest.isEqual(current.getBytes(StandardCharsets.US_ASCII), supplied.getBytes(StandardCharsets.US_ASCII)))
            throw conflict("Review token is stale; reload the record before reviewing again");
        return current;
    }

    private void publicationReady(VerifiableHeritage record) {
        boolean requiredText = switch (record) {
            case VillageHistory history -> nonblank(history.getOverview());
            case HistoricalEvent event -> nonblank(event.getTitle()) && nonblank(event.getDescription());
            case HeritageSite site -> nonblank(site.getName());
            case CulturalHeritage heritage -> nonblank(heritage.getName()) && nonblank(heritage.getDescription());
            default -> false;
        };
        if (!requiredText || !validator.validate(record).isEmpty())
            throw conflict("Record is not ready for publication");
    }

    private boolean nonblank(String value) { return value != null && !value.isBlank(); }

    private void save(VerifiableHeritage record) {
        switch (record) {
            case VillageHistory history -> histories.saveAndFlush(history);
            case HistoricalEvent event -> events.saveAndFlush(event);
            case HeritageSite site -> sites.saveAndFlush(site);
            case CulturalHeritage heritage -> culture.saveAndFlush(heritage);
            default -> throw new IllegalArgumentException("Unsupported Heritage record");
        }
    }

    private HeritageVerificationAuditSnapshot snapshot(VerifiableHeritage record, List<Long> ids, String hash) {
        return new HeritageVerificationAuditSnapshot(record.getVillageId(), record.getVerificationStatus().name(), ids, hash);
    }

    private void audit(HeritageVerificationTarget target, Long id, HeritageVerificationAction action,
            HeritageVerificationAuditSnapshot before, HeritageVerificationAuditSnapshot after, String reason) {
        switch (target) {
            case VILLAGE_HISTORY -> audits.recordVillageHistoryVerification(id, action, before, after, reason);
            case HISTORICAL_EVENT -> audits.recordHistoricalEventVerification(id, action, before, after, reason);
            case HERITAGE_SITE -> audits.recordHeritageSiteVerification(id, action, before, after, reason);
            case CULTURAL_HERITAGE -> audits.recordCulturalHeritageVerification(id, action, before, after, reason);
        }
    }

    private HeritageReviewResponse<?> response(VerifiableHeritage record, List<Long> ids) {
        Object content = switch (record) {
            case VillageHistory e -> new VillageHistoricalOverviewResponse(e.getId(), e.getVillageId(),
                    e.getOverview(), e.getUpdatedAt(), e.getVerificationStatus(), ids);
            case HistoricalEvent e -> new HistoricalEventResponse(e.getId(), e.getVillageId(), e.getTitle(),
                    e.getDescription(), e.getEventDate(), e.getYearFrom(), e.getYearTo(), e.getDatePrecision(),
                    e.getVerificationStatus(), e.getCreatedAt(), ids);
            case HeritageSite e -> new HeritageSiteResponse(e.getId(), e.getVillageId(), e.getName(), e.getSiteType(),
                    e.getDescription(), e.getLatitude(), e.getLongitude(), e.getConditionNotes(), e.getVerificationStatus(), ids);
            case CulturalHeritage e -> new CulturalHeritageCrudResponse(e.getId(), e.getVillageId(), e.getName(),
                    e.getHeritageType(), e.getDescription(), e.getVerificationStatus(), ids);
            default -> throw new IllegalArgumentException("Unsupported Heritage record");
        };
        return new HeritageReviewResponse<>(content, HeritageReviewTokens.of(record, ids));
    }

    private ResponseStatusException conflict(String message) { return error(HttpStatus.CONFLICT, message); }
    private ResponseStatusException error(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
