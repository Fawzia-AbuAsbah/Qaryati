package com.qaryati.village.service;

import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.SourceLookup;
import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.dataquality.api.VillageVerificationAction;
import com.qaryati.dataquality.api.VillageVerificationAuditSnapshot;
import com.qaryati.dataquality.api.VillageVerificationSupport;
import com.qaryati.village.dto.ReopenVillageRequest;
import com.qaryati.village.dto.VerifyVillageRequest;
import com.qaryati.village.entity.Governorate;
import com.qaryati.village.entity.Village;
import com.qaryati.village.entity.VillageName;
import com.qaryati.village.entity.VillageNameType;
import com.qaryati.village.entity.VillageRelation;
import com.qaryati.village.entity.VillageRelationType;
import com.qaryati.village.entity.VillageStatus;
import com.qaryati.village.mapper.VillageMapper;
import com.qaryati.village.mapper.VillageNameMapper;
import com.qaryati.village.mapper.VillageRelationMapper;
import com.qaryati.village.repository.GovernorateRepository;
import com.qaryati.village.repository.LocalAuthorityRepository;
import com.qaryati.village.repository.VillageNameRepository;
import com.qaryati.village.repository.VillageRelationRepository;
import com.qaryati.village.repository.VillageRepository;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Plain service tests with mocked repositories and Data Quality ports. They verify ordering,
 * authorization, readiness rules and the single-transaction call sequence. They make no claim
 * about PostgreSQL row locking, isolation, rollback or concurrent execution.
 */
class VillageVerificationServiceTest {
    static ValidatorFactory validation;

    VillageRepository villages;
    VillageNameRepository names;
    VillageRelationRepository relations;
    VillageVerificationSupport support;
    SourceLookup sources;
    AuditWriter audits;
    VillageVerificationService service;
    Village village;
    List<VillageName> nameRows;
    List<VillageRelation> relationRows;
    List<VillageSourceLink> links;

    @BeforeAll static void open() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void close() { validation.close(); }

    @BeforeEach
    void setup() {
        villages = mock(VillageRepository.class);
        names = mock(VillageNameRepository.class);
        relations = mock(VillageRelationRepository.class);
        support = mock(VillageVerificationSupport.class);
        sources = mock(SourceLookup.class);
        audits = mock(AuditWriter.class);
        service = new VillageVerificationService(villages, names, relations, new VillageMapper(), new VillageNameMapper(),
                new VillageRelationMapper(), support, sources, audits, validation.getValidator());
        village = village(VillageStatus.DRAFT);
        nameRows = new ArrayList<>(List.of(name(11L, "دير غسانة القديمة")));
        relationRows = new ArrayList<>(List.of(relation(21L, "بيت ريما")));
        links = new ArrayList<>(List.of(new VillageSourceLink(4L, "Census note"), new VillageSourceLink(2L, null)));
        when(villages.findById(7L)).thenAnswer(call -> Optional.of(village));
        when(villages.findByIdForUpdate(7L)).thenAnswer(call -> Optional.of(village));
        when(villages.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(names.findByVillageIdOrderByIdAsc(7L)).thenAnswer(call -> List.copyOf(nameRows));
        when(relations.findByVillageIdOrderByIdAsc(7L)).thenAnswer(call -> List.copyOf(relationRows));
        when(support.sourceLinks(7L)).thenAnswer(call -> List.copyOf(links));
        role("ADMIN");
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    static void role(String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    static Village village(VillageStatus status) {
        var governorate = new Governorate();
        governorate.setId(3L);
        var value = new Village();
        value.setId(7L);
        value.setGovernorate(governorate);
        value.setNameAr("دير غسانة");
        value.setNameEn("Deir Ghassana");
        value.setLocationDescription("Ramallah and Al-Bireh governorate");
        value.setLatitude(new BigDecimal("32.035000"));
        value.setLongitude(new BigDecimal("35.105000"));
        value.setStatus(status);
        return value;
    }

    VillageName name(Long id, String text) {
        var value = new VillageName();
        value.setId(id); value.setVillage(village); value.setName(text);
        value.setLanguageCode("ar"); value.setNameType(VillageNameType.HISTORICAL);
        return value;
    }

    VillageRelation relation(Long id, String place) {
        var value = new VillageRelation();
        value.setId(id); value.setVillage(village); value.setRelatedPlaceName(place);
        value.setRelationType(VillageRelationType.NEARBY); value.setDistanceKm(new BigDecimal("3.50"));
        return value;
    }

    String token() { return service.review(7L).reviewToken(); }

    static int status(Runnable call) {
        return assertThrows(ResponseStatusException.class, call::run).getStatusCode().value();
    }

    void assertNoTransition(VillageStatus expected) {
        assertEquals(expected, village.getStatus());
        verify(villages, never()).saveAndFlush(any());
        verifyNoInteractions(audits);
        verify(support, never()).recordCanonicalDecision(anyLong(), any(), any());
    }

    @Test
    void reviewReturnsContentBoundToItsToken() {
        var review = service.review(7L);
        assertEquals(VillageReviewTokens.of(village, nameRows, relationRows, links), review.reviewToken());
        assertEquals(7L, review.village().id());
        assertEquals(VillageStatus.DRAFT, review.village().status());
        assertEquals(List.of(11L), review.names().stream().map(n -> n.id()).toList());
        assertEquals(List.of(21L), review.relations().stream().map(r -> r.id()).toList());
        assertEquals(List.of(4L, 2L), review.sources().stream().map(s -> s.sourceId()).toList());
        assertEquals("Census note", review.sources().getFirst().claimNote());
        verify(villages, never()).findByIdForUpdate(anyLong());
        verifyNoInteractions(audits);
    }

    @Test
    void adminVerifiesInOneLockedSequenceAndAuditsTheExactTransition() {
        String token = token();
        var response = service.verify(7L, new VerifyVillageRequest(token));
        assertEquals(VillageStatus.VERIFIED, village.getStatus());
        assertNotNull(village.getUpdatedAt());
        assertNotEquals(token, response.reviewToken());
        assertEquals(VillageReviewTokens.of(village, nameRows, relationRows, links), response.reviewToken());
        var before = ArgumentCaptor.forClass(VillageVerificationAuditSnapshot.class);
        var after = ArgumentCaptor.forClass(VillageVerificationAuditSnapshot.class);
        var order = inOrder(villages, support, sources, audits);
        order.verify(villages).findByIdForUpdate(7L);
        order.verify(support).sourceLinks(7L);
        order.verify(sources).requireExists(2L);
        order.verify(sources).requireExists(4L);
        order.verify(support).hasUnresolvedConflicts(7L);
        order.verify(villages).saveAndFlush(village);
        order.verify(audits).recordVillageVerification(eq(7L), eq(VillageVerificationAction.VERIFY),
                before.capture(), after.capture(), eq(null));
        order.verify(support).recordCanonicalDecision(7L, VillageVerificationAction.VERIFY, null);
        assertEquals("DRAFT", before.getValue().status());
        assertEquals("VERIFIED", after.getValue().status());
        assertFalse(before.getValue().archived());
        assertEquals(List.of(2L, 4L), before.getValue().sourceIds());
        assertEquals(token, before.getValue().reviewedContentHash());
        assertEquals(response.reviewToken(), after.getValue().reviewedContentHash());
    }

    @ParameterizedTest
    @EnumSource(value = VillageStatus.class, names = {"UNDER_REVIEW", "VERIFIED", "REJECTED"})
    void adminReopensEligibleStatusesWithReasonAndMatchingDecision(VillageStatus current) {
        village.setStatus(current);
        String token = token();
        var response = service.reopen(7L, new ReopenVillageRequest(token, "مراجعة الاسم الإنجليزي"));
        assertEquals(VillageStatus.DRAFT, village.getStatus());
        assertEquals(VillageStatus.DRAFT, response.village().status());
        var before = ArgumentCaptor.forClass(VillageVerificationAuditSnapshot.class);
        var after = ArgumentCaptor.forClass(VillageVerificationAuditSnapshot.class);
        var order = inOrder(villages, audits, support);
        order.verify(villages).findByIdForUpdate(7L);
        order.verify(villages).saveAndFlush(village);
        order.verify(audits).recordVillageVerification(eq(7L), eq(VillageVerificationAction.REOPEN),
                before.capture(), after.capture(), eq("مراجعة الاسم الإنجليزي"));
        order.verify(support).recordCanonicalDecision(7L, VillageVerificationAction.REOPEN, "مراجعة الاسم الإنجليزي");
        assertEquals(current.name(), before.getValue().status());
        assertEquals("DRAFT", after.getValue().status());
        // Withdrawal does not depend on source existence or conflict state.
        verifyNoInteractions(sources);
        verify(support, never()).hasUnresolvedConflicts(anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"VIEWER", "EDITOR", "OTHER"})
    void nonAdminRolesAreForbiddenBeforeAnyRead(String role) {
        role(role);
        String token = "a".repeat(64);
        assertThrows(AccessDeniedException.class, () -> service.review(7L));
        assertThrows(AccessDeniedException.class, () -> service.verify(7L, new VerifyVillageRequest(token)));
        assertThrows(AccessDeniedException.class, () -> service.reopen(7L, new ReopenVillageRequest(token, "reason")));
        verifyNoInteractions(villages, names, relations, support, sources, audits);
    }

    @Test
    void anonymousRequestsAreUnauthenticatedBeforeAnyRead() {
        SecurityContextHolder.clearContext();
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.review(7L));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> service.verify(7L, new VerifyVillageRequest("a".repeat(64))));
        verifyNoInteractions(villages, support, audits);
    }

    @ParameterizedTest
    @EnumSource(value = VillageStatus.class, names = {"UNDER_REVIEW", "VERIFIED", "REJECTED"})
    void verifyRequiresDraft(VillageStatus current) {
        village.setStatus(current);
        String token = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(token))));
        assertNoTransition(current);
    }

    @Test
    void reopenRejectsDraft() {
        String token = token();
        assertEquals(409, status(() -> service.reopen(7L, new ReopenVillageRequest(token, "reason"))));
        assertNoTransition(VillageStatus.DRAFT);
    }

    @Test
    void archivedVillagesAreNeverVerifiedReopenedOrRestored() {
        village.setArchivedAt(Instant.parse("2026-11-01T00:00:00Z"));
        String draftToken = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(draftToken))));
        assertNoTransition(VillageStatus.DRAFT);
        village.setStatus(VillageStatus.VERIFIED);
        String verifiedToken = token();
        assertEquals(409, status(() -> service.reopen(7L, new ReopenVillageRequest(verifiedToken, "reason"))));
        assertNoTransition(VillageStatus.VERIFIED);
        assertNotNull(village.getArchivedAt());
    }

    @Test
    void verifyRequiresAtLeastOneValidExistingSource() {
        links.clear();
        String empty = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(empty))));
        links.add(new VillageSourceLink(-3L, null));
        String legacy = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(legacy))));
        links.clear();
        links.add(new VillageSourceLink(9L, null));
        doThrow(new NoSuchElementException("missing")).when(sources).requireExists(9L);
        String missing = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(missing))));
        assertNoTransition(VillageStatus.DRAFT);
    }

    @Test
    void verifyRejectsOpenOrInReviewConflicts() {
        when(support.hasUnresolvedConflicts(7L)).thenReturn(true);
        String token = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(token))));
        assertNoTransition(VillageStatus.DRAFT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"nameAr", "locationDescription", "coordinates"})
    void verifyRejectsVillagesNotReadyForPublication(String defect) {
        switch (defect) {
            case "nameAr" -> village.setNameAr(" ");
            case "locationDescription" -> village.setLocationDescription("");
            default -> village.setLongitude(null);
        }
        String token = token();
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(token))));
        assertNoTransition(VillageStatus.DRAFT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"edit", "sourceLinked", "claimNote", "nameAdded", "relationChanged", "archived"})
    void reviewedTokenBecomesStaleAfterAnyCoveredChange(String change) {
        String token = token();
        switch (change) {
            case "edit" -> village.setNameEn("Deir Ghassaneh");
            case "sourceLinked" -> links.add(new VillageSourceLink(6L, null));
            case "claimNote" -> links.set(0, new VillageSourceLink(4L, "Revised census note"));
            case "nameAdded" -> nameRows.add(name(12L, "Deir Ghassana"));
            case "relationChanged" -> relationRows.getFirst().setDistanceKm(new BigDecimal("4"));
            default -> village.setArchivedAt(Instant.parse("2026-11-01T00:00:00Z"));
        }
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(token))));
        assertNoTransition(VillageStatus.DRAFT);
    }

    @Test
    void duplicateVerificationWithTheSameReviewIsRejectedAfterTheFirstSucceeds() {
        String token = token();
        service.verify(7L, new VerifyVillageRequest(token));
        assertEquals(409, status(() -> service.verify(7L, new VerifyVillageRequest(token))));
        verify(audits, times(1)).recordVillageVerification(anyLong(), any(), any(), any(), any());
        verify(support, times(1)).recordCanonicalDecision(7L, VillageVerificationAction.VERIFY, null);
    }

    @Test
    void auditFailurePropagatesAndNoDecisionIsRecordedAfterIt() {
        String token = token();
        doThrow(new IllegalStateException("audit unavailable")).when(audits)
                .recordVillageVerification(anyLong(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> service.verify(7L, new VerifyVillageRequest(token)));
        verify(support, never()).recordCanonicalDecision(anyLong(), any(), any());
    }

    @Test
    void decisionRecordFailurePropagatesSoTheTransactionCanRollBack() {
        String token = token();
        doThrow(new IllegalStateException("reviewer disabled")).when(support)
                .recordCanonicalDecision(anyLong(), any(), any());
        assertThrows(IllegalStateException.class, () -> service.verify(7L, new VerifyVillageRequest(token)));
    }

    @Test
    void invalidRequestsAndIdsAreBadRequestsWithoutLocking() {
        assertEquals(400, status(() -> service.verify(7L, new VerifyVillageRequest("ABC"))));
        assertEquals(400, status(() -> service.verify(7L, null)));
        assertEquals(400, status(() -> service.reopen(7L, new ReopenVillageRequest("a".repeat(64), " \t"))));
        assertEquals(400, status(() -> service.review(0L)));
        verify(villages, never()).findByIdForUpdate(anyLong());
        when(villages.findById(8L)).thenReturn(Optional.empty());
        when(villages.findByIdForUpdate(8L)).thenReturn(Optional.empty());
        assertEquals(404, status(() -> service.review(8L)));
        assertEquals(404, status(() -> service.verify(8L, new VerifyVillageRequest("a".repeat(64)))));
        verifyNoInteractions(audits);
    }

    /** Mocked repository honours the public query's own predicate (VERIFIED and unarchived). */
    @Test
    void publicVisibilityFollowsVerificationReopeningAndArchive() {
        when(villages.findByIdAndStatusAndArchivedAtIsNull(eq(7L), any())).thenAnswer(call ->
                village.getStatus() == call.getArgument(1) && village.getArchivedAt() == null
                        ? Optional.of(village) : Optional.empty());
        var publicService = new VillageService(villages, mock(GovernorateRepository.class),
                mock(LocalAuthorityRepository.class), new VillageMapper(), Clock.systemUTC(), audits);
        assertThrows(RuntimeException.class, () -> publicService.getPublicById(7L));

        service.verify(7L, new VerifyVillageRequest(token()));
        var visible = publicService.getPublicById(7L);
        assertEquals(7L, visible.id());
        assertEquals(List.of("id", "nameAr", "nameEn", "governorateId", "localAuthorityId", "latitude", "longitude",
                        "nameOrigin", "locationDescription", "elevationM", "areaKm2"),
                java.util.Arrays.stream(visible.getClass().getRecordComponents()).map(c -> c.getName()).toList());

        service.reopen(7L, new ReopenVillageRequest(token(), "Correct the location description"));
        assertThrows(RuntimeException.class, () -> publicService.getPublicById(7L));

        village.setStatus(VillageStatus.VERIFIED);
        village.setArchivedAt(Instant.parse("2026-11-01T00:00:00Z"));
        assertThrows(RuntimeException.class, () -> publicService.getPublicById(7L));
    }
}
