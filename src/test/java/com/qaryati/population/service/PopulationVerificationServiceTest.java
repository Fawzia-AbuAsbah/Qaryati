package com.qaryati.population.service;

import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.PopulationVerificationAction;
import com.qaryati.dataquality.api.PopulationVerificationAuditSnapshot;
import com.qaryati.dataquality.api.SourceLookup;
import com.qaryati.population.dto.ReopenPopulationRequest;
import com.qaryati.population.dto.VerifyPopulationRequest;
import com.qaryati.population.entity.Methodology;
import com.qaryati.population.entity.PopulationRecord;
import com.qaryati.population.entity.VerificationStatus;
import com.qaryati.population.mapper.PopulationRecordMapper;
import com.qaryati.population.repository.PopulationRecordRepository;
import com.qaryati.village.api.VillageLookupApi;
import com.qaryati.village.api.VillageLookupResult;
import com.qaryati.village.api.VillageLookupStatus;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Plain service tests with mocked repositories and ports: authorization, ordering, readiness and
 * the single-transaction call sequence. No claim is made about PostgreSQL row locks, isolation,
 * rollback or concurrent execution.
 */
class PopulationVerificationServiceTest {
    static ValidatorFactory validation;
    PopulationRecordRepository repository;
    VillageLookupApi villages;
    SourceLookup sources;
    AuditWriter audits;
    PopulationVerificationService service;
    PopulationRecord record;

    @BeforeAll static void open() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void close() { validation.close(); }

    @BeforeEach
    void setup() {
        repository = mock(PopulationRecordRepository.class);
        villages = mock(VillageLookupApi.class);
        sources = mock(SourceLookup.class);
        audits = mock(AuditWriter.class);
        service = new PopulationVerificationService(repository, new PopulationRecordMapper(), villages, sources, audits,
                validation.getValidator());
        record = record(Methodology.CENSUS, null, VerificationStatus.DRAFT);
        when(repository.findById(9L)).thenAnswer(call -> Optional.of(record));
        when(repository.findByIdForUpdate(9L)).thenAnswer(call -> Optional.of(record));
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        village(VillageLookupStatus.VERIFIED, false);
        role("ADMIN");
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    static void role(String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    static PopulationRecord record(Methodology methodology, String notes, VerificationStatus status) {
        var value = new PopulationRecord(7L, 2017, LocalDate.of(2017, 12, 1), 1677, methodology, 4L, notes);
        ReflectionTestUtils.setField(value, "id", 9L);
        ReflectionTestUtils.setField(value, "verificationStatus", status);
        ReflectionTestUtils.setField(value, "createdAt", Instant.parse("2026-11-01T00:00:00Z"));
        ReflectionTestUtils.setField(value, "updatedAt", Instant.parse("2026-11-02T00:00:00Z"));
        return value;
    }

    void village(VillageLookupStatus status, boolean archived) {
        when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, status, archived)));
    }

    String token() { return service.review(9L).reviewToken(); }

    static int status(Runnable call) {
        return assertThrows(ResponseStatusException.class, call::run).getStatusCode().value();
    }

    void assertNoTransition(VerificationStatus expected) {
        assertEquals(expected, record.getVerificationStatus());
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(audits);
    }

    @Test
    void reviewReturnsTheRecordBoundToItsDeterministicToken() {
        var review = service.review(9L);
        assertEquals(PopulationReviewTokens.of(record), review.reviewToken());
        assertEquals(review.reviewToken(), service.review(9L).reviewToken());
        assertEquals(9L, review.record().id());
        assertEquals(Methodology.CENSUS, review.record().methodology());
        assertEquals(VerificationStatus.DRAFT, review.record().verificationStatus());
        verify(repository, never()).findByIdForUpdate(anyLong());
        verifyNoInteractions(audits);
    }

    @Test
    void adminVerifiesCensusRecordInOneLockedSequence() {
        String token = token();
        var response = service.verify(9L, new VerifyPopulationRequest(token));
        assertEquals(VerificationStatus.VERIFIED, record.getVerificationStatus());
        assertEquals(PopulationReviewTokens.of(record), response.reviewToken());
        assertNotEquals(token, response.reviewToken());
        var before = ArgumentCaptor.forClass(PopulationVerificationAuditSnapshot.class);
        var after = ArgumentCaptor.forClass(PopulationVerificationAuditSnapshot.class);
        var order = inOrder(repository, villages, sources, audits);
        order.verify(repository).findByIdForUpdate(9L);
        order.verify(villages).findById(7L);
        order.verify(sources).requireExists(4L);
        order.verify(repository).saveAndFlush(record);
        order.verify(audits).recordPopulationVerification(eq(9L), eq(PopulationVerificationAction.VERIFY),
                before.capture(), after.capture(), eq(null));
        assertEquals(new PopulationVerificationAuditSnapshot(7L, 4L, "DRAFT", token), before.getValue());
        assertEquals(new PopulationVerificationAuditSnapshot(7L, 4L, "VERIFIED", response.reviewToken()), after.getValue());
    }

    @Test
    void estimateRecordsRequireAMethodologyNoteAndCensusRecordsDoNot() {
        record = record(Methodology.ESTIMATE, "  ", VerificationStatus.DRAFT);
        String blank = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(blank))));
        assertNoTransition(VerificationStatus.DRAFT);
        record = record(Methodology.ESTIMATE, "PCBS mid-year projection published 2021; not a census count", VerificationStatus.DRAFT);
        service.verify(9L, new VerifyPopulationRequest(token()));
        assertEquals(VerificationStatus.VERIFIED, record.getVerificationStatus());
        assertEquals(Methodology.ESTIMATE, record.getMethodology());
    }

    @ParameterizedTest
    @EnumSource(value = Methodology.class, names = {"CENSUS", "REGISTER", "OTHER"})
    void nonEstimateMethodologiesNeedNoNote(Methodology methodology) {
        record = record(methodology, null, VerificationStatus.DRAFT);
        service.verify(9L, new VerifyPopulationRequest(token()));
        assertEquals(VerificationStatus.VERIFIED, record.getVerificationStatus());
    }

    @ParameterizedTest
    @EnumSource(value = VerificationStatus.class, names = {"UNDER_REVIEW", "VERIFIED", "REJECTED", "DISPUTED"})
    void adminReopensEveryNonDraftStatusWithReason(VerificationStatus current) {
        record = record(Methodology.CENSUS, null, current);
        String token = token();
        var response = service.reopen(9L, new ReopenPopulationRequest(token, "تصحيح سنة المرجع"));
        assertEquals(VerificationStatus.DRAFT, record.getVerificationStatus());
        assertEquals(VerificationStatus.DRAFT, response.record().verificationStatus());
        var before = ArgumentCaptor.forClass(PopulationVerificationAuditSnapshot.class);
        verify(audits).recordPopulationVerification(eq(9L), eq(PopulationVerificationAction.REOPEN),
                before.capture(), any(), eq("تصحيح سنة المرجع"));
        assertEquals(current.name(), before.getValue().status());
    }

    @Test
    void reopenStillWorksWhenParentIsIneligibleOrSourceIsGone() {
        record = record(Methodology.CENSUS, null, VerificationStatus.VERIFIED);
        village(VillageLookupStatus.DRAFT, true);
        doThrow(new NoSuchElementException("gone")).when(sources).requireExists(anyLong());
        service.reopen(9L, new ReopenPopulationRequest(token(), "Parent village withdrawn"));
        assertEquals(VerificationStatus.DRAFT, record.getVerificationStatus());
        verifyNoInteractions(villages, sources);
    }

    @ParameterizedTest
    @ValueSource(strings = {"VIEWER", "EDITOR", "OTHER"})
    void nonAdminRolesAreForbiddenBeforeAnyRead(String role) {
        role(role);
        String token = "a".repeat(64);
        assertThrows(AccessDeniedException.class, () -> service.review(9L));
        assertThrows(AccessDeniedException.class, () -> service.verify(9L, new VerifyPopulationRequest(token)));
        assertThrows(AccessDeniedException.class, () -> service.reopen(9L, new ReopenPopulationRequest(token, "reason")));
        verifyNoInteractions(repository, villages, sources, audits);
    }

    @Test
    void anonymousRequestsAreUnauthenticatedBeforeAnyRead() {
        SecurityContextHolder.clearContext();
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> service.review(9L));
        assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> service.verify(9L, new VerifyPopulationRequest("a".repeat(64))));
        verifyNoInteractions(repository, audits);
    }

    @ParameterizedTest
    @EnumSource(value = VerificationStatus.class, names = {"UNDER_REVIEW", "VERIFIED", "REJECTED", "DISPUTED"})
    void verifyRequiresDraft(VerificationStatus current) {
        record = record(Methodology.CENSUS, null, current);
        String token = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(token))));
        assertNoTransition(current);
    }

    @Test
    void reopenRejectsDraft() {
        String token = token();
        assertEquals(409, status(() -> service.reopen(9L, new ReopenPopulationRequest(token, "reason"))));
        assertNoTransition(VerificationStatus.DRAFT);
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,false", "UNDER_REVIEW,false", "REJECTED,false", "VERIFIED,true"})
    void verifyRequiresAVerifiedUnarchivedParent(VillageLookupStatus status, boolean archived) {
        village(status, archived);
        String token = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(token))));
        assertNoTransition(VerificationStatus.DRAFT);
    }

    @Test
    void verifyRejectsAMissingParentOrSource() {
        when(villages.findById(7L)).thenReturn(Optional.empty());
        String missingParent = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(missingParent))));
        village(VillageLookupStatus.VERIFIED, false);
        doThrow(new NoSuchElementException("missing")).when(sources).requireExists(4L);
        String missingSource = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(missingSource))));
        assertNoTransition(VerificationStatus.DRAFT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"yearLow", "yearHigh", "dateYear", "count", "methodology"})
    void verifyRejectsObservationsThatViolateTheSchemaRules(String defect) {
        switch (defect) {
            case "yearLow" -> { ReflectionTestUtils.setField(record, "referenceYear", 1799); ReflectionTestUtils.setField(record, "referenceDate", null); }
            case "yearHigh" -> { ReflectionTestUtils.setField(record, "referenceYear", 2201); ReflectionTestUtils.setField(record, "referenceDate", null); }
            case "dateYear" -> ReflectionTestUtils.setField(record, "referenceDate", LocalDate.of(2018, 1, 1));
            case "count" -> ReflectionTestUtils.setField(record, "populationCount", -1);
            default -> ReflectionTestUtils.setField(record, "methodology", null);
        }
        String token = token();
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(token))));
        assertNoTransition(VerificationStatus.DRAFT);
    }

    @Test
    void zeroPopulationAndMissingReferenceDateAreAccepted() {
        ReflectionTestUtils.setField(record, "populationCount", 0);
        ReflectionTestUtils.setField(record, "referenceDate", null);
        service.verify(9L, new VerifyPopulationRequest(token()));
        assertEquals(VerificationStatus.VERIFIED, record.getVerificationStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {"count", "year", "date", "methodology", "source", "notes", "status"})
    void tokenBecomesStaleAfterAnyCoveredChange(String change) {
        String token = token();
        switch (change) {
            case "count" -> ReflectionTestUtils.setField(record, "populationCount", 1678);
            case "year" -> { ReflectionTestUtils.setField(record, "referenceYear", 2018); ReflectionTestUtils.setField(record, "referenceDate", null); }
            case "date" -> ReflectionTestUtils.setField(record, "referenceDate", LocalDate.of(2017, 12, 2));
            case "methodology" -> ReflectionTestUtils.setField(record, "methodology", Methodology.REGISTER);
            case "source" -> ReflectionTestUtils.setField(record, "sourceId", 5L);
            case "notes" -> ReflectionTestUtils.setField(record, "notes", "new note");
            default -> ReflectionTestUtils.setField(record, "verificationStatus", VerificationStatus.UNDER_REVIEW);
        }
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(token))));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(audits);
    }

    @Test
    void duplicateApprovalWithTheSameReviewIsRejected() {
        String token = token();
        service.verify(9L, new VerifyPopulationRequest(token));
        assertEquals(409, status(() -> service.verify(9L, new VerifyPopulationRequest(token))));
        verify(audits, times(1)).recordPopulationVerification(anyLong(), any(), any(), any(), any());
    }

    @Test
    void auditFailurePropagates() {
        String token = token();
        doThrow(new IllegalStateException("audit unavailable")).when(audits)
                .recordPopulationVerification(anyLong(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> service.verify(9L, new VerifyPopulationRequest(token)));
    }

    @Test
    void invalidRequestsIdsAndMissingRecords() {
        assertEquals(400, status(() -> service.verify(9L, new VerifyPopulationRequest("ABC"))));
        assertEquals(400, status(() -> service.verify(9L, null)));
        assertEquals(400, status(() -> service.reopen(9L, new ReopenPopulationRequest("a".repeat(64), "\t "))));
        assertEquals(400, status(() -> service.review(-1L)));
        verify(repository, never()).findByIdForUpdate(anyLong());
        when(repository.findById(10L)).thenReturn(Optional.empty());
        when(repository.findByIdForUpdate(10L)).thenReturn(Optional.empty());
        assertEquals(404, status(() -> service.review(10L)));
        assertEquals(404, status(() -> service.verify(10L, new VerifyPopulationRequest("a".repeat(64)))));
        verifyNoInteractions(audits);
    }

    @Test
    void entityTransitionsRejectInvalidStates() {
        assertThrows(IllegalStateException.class, record::reopenForRevision);
        record.verifyDraft();
        assertThrows(IllegalStateException.class, record::verifyDraft);
        assertThrows(RuntimeException.class, record::requireDraft);
    }

    /** Mocked repository honours the public query predicate; the real public service checks the parent. */
    @Test
    void publicVisibilityFollowsRecordAndParentEligibility() {
        when(repository.findByVillageIdAndVerificationStatus(eq(7L), any(), any(Pageable.class))).thenAnswer(call ->
                new PageImpl<>(record.getVerificationStatus() == call.getArgument(1) ? List.of(record) : List.of()));
        var publicService = new PublicPopulationRecordService(repository, villages);
        assertEquals(0, publicService.getByVillageId(7L, 0, 20).content().size());

        service.verify(9L, new VerifyPopulationRequest(token()));
        var visible = publicService.getByVillageId(7L, 0, 20).content();
        assertEquals(1, visible.size());
        assertEquals(List.of("referenceYear", "referenceDate", "populationCount"),
                java.util.Arrays.stream(visible.getFirst().getClass().getRecordComponents()).map(c -> c.getName()).toList());

        village(VillageLookupStatus.DRAFT, false);
        assertThrows(RuntimeException.class, () -> publicService.getByVillageId(7L, 0, 20));
        village(VillageLookupStatus.VERIFIED, true);
        assertThrows(RuntimeException.class, () -> publicService.getByVillageId(7L, 0, 20));

        village(VillageLookupStatus.VERIFIED, false);
        service.reopen(9L, new ReopenPopulationRequest(token(), "Correct the count"));
        assertEquals(0, publicService.getByVillageId(7L, 0, 20).content().size());
    }
}
