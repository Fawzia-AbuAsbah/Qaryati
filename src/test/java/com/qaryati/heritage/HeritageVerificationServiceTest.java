package com.qaryati.heritage;

import com.qaryati.dataquality.api.*;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.service.*;
import com.qaryati.village.api.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Plain service tests: no application context, persistence or database-lock claims. */
class HeritageVerificationServiceTest {
    static ValidatorFactory validation;
    HeritageVerificationFixture f;
    @BeforeAll static void open() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void close() { validation.close(); }
    @BeforeEach void setup() { f = new HeritageVerificationFixture(validation.getValidator()); role("ADMIN"); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    static void role(String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    static void status(int expected, Runnable call) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, call::run).getStatusCode().value());
    }
    void unchanged(VerificationStatus expected) {
        assertEquals(expected, f.record.getVerificationStatus());
        verifyNoInteractions(f.audits);
        for (Object repo : List.of(f.histories, f.events, f.sites, f.culture))
            assertTrue(mockingDetails(repo).getInvocations().stream().noneMatch(i ->
                    Set.of("save", "saveAndFlush", "delete", "flush").contains(i.getMethod().getName())));
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void adminAloneVerifiesAndAuditsExactTransition(HeritageVerificationTarget target) {
        f.prepare(target);
        String token = f.token();
        var response = f.service.verify(target, 3L, new VerifyHeritageRequest(token));
        assertEquals(VerificationStatus.VERIFIED, f.record.getVerificationStatus());
        assertNotEquals(token, response.reviewToken());
        assertEquals(HeritageReviewTokens.of(f.record, List.of(2L, 4L)), response.reviewToken());
        verify(f.sources).requireExists(2L); verify(f.sources).requireExists(4L);
        var before = ArgumentCaptor.forClass(HeritageVerificationAuditSnapshot.class);
        var after = ArgumentCaptor.forClass(HeritageVerificationAuditSnapshot.class);
        assertAudit(target, HeritageVerificationAction.VERIFY, before, after, null);
        assertEquals("DRAFT", before.getValue().verificationStatus());
        assertEquals("VERIFIED", after.getValue().verificationStatus());
        assertEquals(List.of(2L, 4L), before.getValue().sourceIds());
        assertEquals(token, before.getValue().reviewedContentHash());
        assertEquals(response.reviewToken(), after.getValue().reviewedContentHash());
        assertEquals(1L, before.getValue().villageId());
        var order = inOrder(f.repository(target), f.links(target), f.villages, f.sources, f.audits);
        switch (target) {
            case VILLAGE_HISTORY -> order.verify(f.histories).findByIdForUpdate(3L);
            case HISTORICAL_EVENT -> order.verify(f.events).findByIdForUpdate(3L);
            case HERITAGE_SITE -> order.verify(f.sites).findByIdForUpdate(3L);
            case CULTURAL_HERITAGE -> order.verify(f.culture).findByIdForUpdate(3L);
        }
        switch (target) {
            case VILLAGE_HISTORY -> order.verify(f.historyLinks).sourceIds(3L);
            case HISTORICAL_EVENT -> order.verify(f.eventLinks).sourceIds(3L);
            case HERITAGE_SITE -> order.verify(f.siteLinks).sourceIds(3L);
            case CULTURAL_HERITAGE -> order.verify(f.cultureLinks).sourceIds(3L);
        }
        order.verify(f.villages).findById(1L);
        order.verify(f.sources).requireExists(2L);
        order.verify(f.sources).requireExists(4L);
        switch (target) {
            case VILLAGE_HISTORY -> order.verify(f.histories).saveAndFlush((VillageHistory) f.record);
            case HISTORICAL_EVENT -> order.verify(f.events).saveAndFlush((HistoricalEvent) f.record);
            case HERITAGE_SITE -> order.verify(f.sites).saveAndFlush((HeritageSite) f.record);
            case CULTURAL_HERITAGE -> order.verify(f.culture).saveAndFlush((CulturalHeritage) f.record);
        }
        switch (target) {
            case VILLAGE_HISTORY -> order.verify(f.audits).recordVillageHistoryVerification(eq(3L), eq(HeritageVerificationAction.VERIFY), any(), any(), isNull());
            case HISTORICAL_EVENT -> order.verify(f.audits).recordHistoricalEventVerification(eq(3L), eq(HeritageVerificationAction.VERIFY), any(), any(), isNull());
            case HERITAGE_SITE -> order.verify(f.audits).recordHeritageSiteVerification(eq(3L), eq(HeritageVerificationAction.VERIFY), any(), any(), isNull());
            case CULTURAL_HERITAGE -> order.verify(f.audits).recordCulturalHeritageVerification(eq(3L), eq(HeritageVerificationAction.VERIFY), any(), any(), isNull());
        }
        order.verifyNoMoreInteractions();
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void recoversEveryNonDraftStateWithoutParentOrSourceExistenceChecks(HeritageVerificationTarget target) {
        f.prepare(target);
        for (var state : VerificationStatus.values()) {
            if (state == VerificationStatus.DRAFT) continue;
            reset(f.audits);
            ReflectionTestUtils.setField(f.record, "verificationStatus", state);
            f.links(target, List.of());
            var token = HeritageReviewTokens.of(f.record, List.of());
            var response = f.service.reopen(target, 3L, new ReopenHeritageRequest(token, " Repair references "));
            assertEquals(VerificationStatus.DRAFT, f.record.getVerificationStatus());
            assertNotEquals(token, response.reviewToken());
            var before = ArgumentCaptor.forClass(HeritageVerificationAuditSnapshot.class);
            var after = ArgumentCaptor.forClass(HeritageVerificationAuditSnapshot.class);
            assertAudit(target, HeritageVerificationAction.REOPEN, before, after, " Repair references ");
            assertEquals(state.name(), before.getValue().verificationStatus());
            assertEquals("DRAFT", after.getValue().verificationStatus());
            assertEquals(List.of(), after.getValue().sourceIds());
        }
        verifyNoInteractions(f.villages, f.sources);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void directServiceRequiresAdminForAllOperationsBeforeProviderAccess(HeritageVerificationTarget target) {
        for (var denied : List.of("VIEWER", "EDITOR", "OTHER")) {
            role(denied);
            assertThrows(AccessDeniedException.class, () -> f.service.review(target, 3L));
            assertThrows(AccessDeniedException.class, () -> f.service.verify(target, 3L, null));
            assertThrows(AccessDeniedException.class, () -> f.service.reopen(target, 3L, null));
        }
        for (var auth : Arrays.asList(null, new AnonymousAuthenticationToken("key", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))),
                new UsernamePasswordAuthenticationToken("admin", "password"))) {
            SecurityContextHolder.getContext().setAuthentication(auth);
            assertThrows(AuthenticationCredentialsNotFoundException.class, () -> f.service.review(target, 3L));
            assertThrows(AuthenticationCredentialsNotFoundException.class, () -> f.service.verify(target, 3L, null));
            assertThrows(AuthenticationCredentialsNotFoundException.class, () -> f.service.reopen(target, 3L, null));
        }
        verifyNoInteractions(f.histories, f.events, f.sites, f.culture, f.audits, f.villages, f.sources,
                f.historyLinks, f.eventLinks, f.siteLinks, f.cultureLinks);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void missingRecordsAndInvalidIdsFailWithoutMutation(HeritageVerificationTarget target) {
        for (Long id : Arrays.asList(null, 0L, -1L)) {
            status(400, () -> f.service.review(target, id));
            status(400, () -> f.service.verify(target, id, new VerifyHeritageRequest("a".repeat(64))));
            status(400, () -> f.service.reopen(target, id, new ReopenHeritageRequest("a".repeat(64), "reason")));
        }
        verifyNoInteractions(f.histories, f.events, f.sites, f.culture);
        status(404, () -> f.service.review(target, 3L));
        status(404, () -> f.service.verify(target, 3L, new VerifyHeritageRequest("a".repeat(64))));
        status(404, () -> f.service.reopen(target, 3L, new ReopenHeritageRequest("a".repeat(64), "reason")));
        verifyNoInteractions(f.audits, f.villages, f.sources, f.historyLinks, f.eventLinks, f.siteLinks, f.cultureLinks);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void malformedRequestsFailBeforeLocking(HeritageVerificationTarget target) {
        for (String token : Arrays.asList(null, "", " ", "a".repeat(63), "g".repeat(64), "A".repeat(64), "a".repeat(65))) {
            status(400, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(token)));
            status(400, () -> f.service.reopen(target, 3L, new ReopenHeritageRequest(token, "reason")));
        }
        for (String reason : Arrays.asList(null, "", " \t\n"))
            status(400, () -> f.service.reopen(target, 3L, new ReopenHeritageRequest("a".repeat(64), reason)));
        status(400, () -> f.service.verify(target, 3L, null));
        status(400, () -> f.service.reopen(target, 3L, null));
        verifyNoInteractions(f.histories, f.events, f.sites, f.culture, f.audits);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void staleTokenIsRecomputedUnderLockBeforeEligibilityChecks(HeritageVerificationTarget target) {
        f.prepare(target);
        status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest("a".repeat(64))));
        ReflectionTestUtils.setField(f.record, "verificationStatus", VerificationStatus.VERIFIED);
        status(409, () -> f.service.reopen(target, 3L, new ReopenHeritageRequest("b".repeat(64), "reason")));
        unchanged(VerificationStatus.VERIFIED);
        verifyNoInteractions(f.villages, f.sources);
        assertEquals(2, mockingDetails(f.repository(target)).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("findByIdForUpdate")).count());
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void statusAndSourcesChangedSinceReviewInvalidateToken(HeritageVerificationTarget target) {
        f.prepare(target);
        String old = f.service.review(target, 3L).reviewToken();
        f.links(target, List.of(2L));
        status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(old)));
        f.links(target, List.of(2L, 4L));
        ReflectionTestUtils.setField(f.record, "verificationStatus", VerificationStatus.UNDER_REVIEW);
        status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(old)));
        unchanged(VerificationStatus.UNDER_REVIEW);
        verifyNoInteractions(f.villages, f.sources);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void rejectsEveryNonDraftApprovalAndRepeatedReopen(HeritageVerificationTarget target) {
        f.prepare(target);
        for (var state : VerificationStatus.values()) {
            ReflectionTestUtils.setField(f.record, "verificationStatus", state);
            if (state == VerificationStatus.DRAFT)
                status(409, () -> f.service.reopen(target, 3L, new ReopenHeritageRequest(f.token(), "reason")));
            else status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
            unchanged(state);
        }
        verifyNoInteractions(f.villages, f.sources);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void rejectsMissingArchivedAndUnverifiedParents(HeritageVerificationTarget target) {
        f.prepare(target);
        when(f.villages.findById(1L)).thenReturn(Optional.empty());
        status(404, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
        for (var state : VillageLookupStatus.values()) {
            for (boolean archived : List.of(false, true)) {
                if (state == VillageLookupStatus.VERIFIED && !archived) continue;
                when(f.villages.findById(1L)).thenReturn(Optional.of(new VillageLookupResult(1L, state, archived)));
                status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
                unchanged(VerificationStatus.DRAFT);
            }
        }
        verifyNoInteractions(f.sources);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void rejectsUncitedOrInvalidPersistedSources(HeritageVerificationTarget target) {
        f.prepare(target);
        f.links(target, List.of());
        status(409, () -> f.service.verify(target, 3L,
                new VerifyHeritageRequest(HeritageReviewTokens.of(f.record, List.of()))));
        f.links(target, List.of(2L, 4L));
        doThrow(new NoSuchElementException("private source")).when(f.sources).requireExists(4L);
        status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
        for (List<Long> ids : Arrays.asList(null, List.of(0L), List.of(-1L), Arrays.asList((Long) null))) {
            f.links(target, ids);
            status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
        }
        unchanged(VerificationStatus.DRAFT);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void rejectsBlankPublicationTextWithoutChangingCrudValidation(HeritageVerificationTarget target) {
        f.prepare(target);
        List<String> required = switch (target) {
            case VILLAGE_HISTORY -> List.of("overview");
            case HISTORICAL_EVENT -> List.of("title", "description");
            case HERITAGE_SITE -> List.of("name");
            case CULTURAL_HERITAGE -> List.of("name", "description");
        };
        for (var field : required) {
            Object original = ReflectionTestUtils.getField(f.record, field);
            for (String invalid : Arrays.asList(null, "", " \t\n")) {
                ReflectionTestUtils.setField(f.record, field, invalid);
                status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token())));
                unchanged(VerificationStatus.DRAFT);
            }
            ReflectionTestUtils.setField(f.record, field, original);
        }
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void auditFailurePropagatesWithoutRetryOrSuccess(HeritageVerificationTarget target) {
        f.prepare(target);
        var failure = new IllegalStateException("audit failure");
        switch (target) {
            case VILLAGE_HISTORY -> doThrow(failure).when(f.audits).recordVillageHistoryVerification(anyLong(), any(), any(), any(), any());
            case HISTORICAL_EVENT -> doThrow(failure).when(f.audits).recordHistoricalEventVerification(anyLong(), any(), any(), any(), any());
            case HERITAGE_SITE -> doThrow(failure).when(f.audits).recordHeritageSiteVerification(anyLong(), any(), any(), any(), any());
            case CULTURAL_HERITAGE -> doThrow(failure).when(f.audits).recordCulturalHeritageVerification(anyLong(), any(), any(), any(), any());
        }
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> f.service.verify(target, 3L, new VerifyHeritageRequest(f.token()))));
        assertEquals(1, mockingDetails(f.audits).getInvocations().size());
        // Provider doubles cannot prove database rollback or restore the mutated in-memory entity.
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void reviewReturnsCurrentProtectedContentAndDoesNotMutate(HeritageVerificationTarget target) {
        f.prepare(target);
        var response = f.service.review(target, 3L);
        assertEquals(f.token(), response.reviewToken());
        assertNotNull(response.record());
        unchanged(VerificationStatus.DRAFT);
        verifyNoInteractions(f.villages, f.sources);
        assertTrue(mockingDetails(f.repository(target)).getInvocations().stream()
                .noneMatch(i -> i.getMethod().getName().equals("findByIdForUpdate")));
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void entityTransitionsPreserveDraftOnlyContentMutation(HeritageVerificationTarget target) {
        var record = f.prepare(target);
        assertThrows(IllegalStateException.class, record::reopenForRevision);
        record.verifyDraft();
        assertThrows(IllegalStateException.class, record::verifyDraft);
        switch (record) {
            case VillageHistory e -> assertThrows(IllegalStateException.class, e::requireDraftMutation);
            case HistoricalEvent e -> assertThrows(IllegalStateException.class, e::requireDraftMutation);
            case HeritageSite e -> assertThrows(IllegalStateException.class, e::requireDraftMutation);
            case CulturalHeritage e -> assertThrows(IllegalStateException.class, e::requireDraftMutation);
            default -> fail("Unsupported test record");
        }
        record.reopenForRevision();
        assertEquals(VerificationStatus.DRAFT, record.getVerificationStatus());
        record.verifyDraft();
        assertEquals(VerificationStatus.VERIFIED, record.getVerificationStatus());
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void legacyInvalidSourceIdsRemainReviewableAndReopenableButCannotBeApproved(HeritageVerificationTarget target) {
        f.prepare(target);
        f.record.verifyDraft();
        f.links(target, List.of(0L, -1L));
        var review = f.service.review(target, 3L);
        f.service.reopen(target, 3L, new ReopenHeritageRequest(review.reviewToken(), "Repair legacy associations"));
        assertEquals(VerificationStatus.DRAFT, f.record.getVerificationStatus());
        verifyNoInteractions(f.villages, f.sources);
        clearInvocations(f.audits, f.repository(target));
        String fresh = f.service.review(target, 3L).reviewToken();
        status(409, () -> f.service.verify(target, 3L, new VerifyHeritageRequest(fresh)));
        unchanged(VerificationStatus.DRAFT);
        verifyNoInteractions(f.sources);
    }

    private void assertAudit(HeritageVerificationTarget target, HeritageVerificationAction action,
            ArgumentCaptor<HeritageVerificationAuditSnapshot> before,
            ArgumentCaptor<HeritageVerificationAuditSnapshot> after, String reason) {
        switch (target) {
            case VILLAGE_HISTORY -> verify(f.audits).recordVillageHistoryVerification(eq(3L), eq(action), before.capture(), after.capture(), eq(reason));
            case HISTORICAL_EVENT -> verify(f.audits).recordHistoricalEventVerification(eq(3L), eq(action), before.capture(), after.capture(), eq(reason));
            case HERITAGE_SITE -> verify(f.audits).recordHeritageSiteVerification(eq(3L), eq(action), before.capture(), after.capture(), eq(reason));
            case CULTURAL_HERITAGE -> verify(f.audits).recordCulturalHeritageVerification(eq(3L), eq(action), before.capture(), after.capture(), eq(reason));
        }
    }
}
