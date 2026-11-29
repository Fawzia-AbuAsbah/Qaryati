package com.qaryati.dataquality.service;

import com.qaryati.dataquality.api.*;
import com.qaryati.dataquality.entity.AuditLog;
import com.qaryati.dataquality.repository.AuditLogRepository;
import com.qaryati.security.api.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real audit mapping/actor resolution with repository doubles; no database persistence claims. */
class HeritageVerificationAuditTest {
    final AuditLogRepository repository = mock(AuditLogRepository.class);
    final UserLookup users = mock(UserLookup.class);
    final AuditWriterService writer = new AuditWriterService(new AuditLogService(repository, users));
    final HeritageVerificationAuditSnapshot draft = snapshot("DRAFT", "a");
    final HeritageVerificationAuditSnapshot approved = snapshot("VERIFIED", "b");
    @BeforeEach void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("reviewer", null, List.of()));
        when(users.findByUsername("reviewer")).thenReturn(Optional.of(new UserSummary(42L, true)));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    static HeritageVerificationAuditSnapshot snapshot(String status, String hash) {
        return new HeritageVerificationAuditSnapshot(1L, status, List.of(4L, 2L, 4L), hash.repeat(64));
    }

    @Test void allFourTypedMethodsRecordExactActionsActorMetadataAndReason() {
        List<Consumer<HeritageVerificationAction>> methods = List.of(
                action -> writer.recordVillageHistoryVerification(3L, action,
                        action == HeritageVerificationAction.VERIFY ? draft : approved,
                        action == HeritageVerificationAction.VERIFY ? approved : draft, "Reopen reason"),
                action -> writer.recordHistoricalEventVerification(3L, action,
                        action == HeritageVerificationAction.VERIFY ? draft : approved,
                        action == HeritageVerificationAction.VERIFY ? approved : draft, "Reopen reason"),
                action -> writer.recordHeritageSiteVerification(3L, action,
                        action == HeritageVerificationAction.VERIFY ? draft : approved,
                        action == HeritageVerificationAction.VERIFY ? approved : draft, "Reopen reason"),
                action -> writer.recordCulturalHeritageVerification(3L, action,
                        action == HeritageVerificationAction.VERIFY ? draft : approved,
                        action == HeritageVerificationAction.VERIFY ? approved : draft, "Reopen reason"));
        for (var method : methods) for (var action : HeritageVerificationAction.values()) method.accept(action);
        var logs = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository, times(8)).save(logs.capture());
        var types = List.of("VILLAGE_HISTORY", "HISTORICAL_EVENT", "HERITAGE_SITE", "CULTURAL_HERITAGE");
        for (int index = 0; index < 8; index++) {
            var log = logs.getAllValues().get(index);
            boolean verifying = index % 2 == 0;
            assertEquals(types.get(index / 2), log.getEntityType());
            assertEquals(3L, log.getEntityId());
            assertEquals(42L, log.getActorUserId());
            assertEquals("reviewer", log.getActorLabel());
            assertEquals(verifying ? "VERIFY" : "UPDATE", log.getAction());
            assertEquals(verifying ? "Heritage record verified" : "Reopen reason", log.getReason());
            assertEquals(Map.of("villageId", 1L, "verificationStatus", verifying ? "DRAFT" : "VERIFIED",
                    "sourceIds", List.of(2L, 4L), "reviewedContentHash", (verifying ? "a" : "b").repeat(64)), log.getBeforeData());
            assertEquals(Map.of("villageId", 1L, "verificationStatus", verifying ? "VERIFIED" : "DRAFT",
                    "sourceIds", List.of(2L, 4L), "reviewedContentHash", (verifying ? "b" : "a").repeat(64)), log.getAfterData());
        }
    }

    @Test void snapshotAllowsOnlyReviewedMetadataAndNeverEditorialContent() {
        assertEquals(List.of("villageId", "verificationStatus", "sourceIds", "reviewedContentHash"),
                Arrays.stream(HeritageVerificationAuditSnapshot.class.getRecordComponents()).map(c -> c.getName()).toList());
        assertEquals(List.of("CREATE", "UPDATE", "DELETE"), Arrays.stream(AuditAction.values()).map(Enum::name).toList());
        assertEquals(List.of(2L, 4L), draft.sourceIds());
        assertThrows(UnsupportedOperationException.class, () -> draft.sourceIds().add(9L));
    }

    @Test void rejectsInvalidTransitionReasonsAndChangedAssociationsBeforeWriting() {
        for (String reason : Arrays.asList(null, "", " "))
            assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                    HeritageVerificationAction.REOPEN, approved, draft, reason));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                HeritageVerificationAction.VERIFY, approved, draft, null));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                HeritageVerificationAction.REOPEN, draft, draft, "reason"));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                null, draft, approved, null));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                HeritageVerificationAction.VERIFY, null, approved, null));
        var changed = new HeritageVerificationAuditSnapshot(1L, "VERIFIED", List.of(9L), "b".repeat(64));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                HeritageVerificationAction.VERIFY, draft, changed, null));
        var invalidDraft = new HeritageVerificationAuditSnapshot(1L, "DRAFT", List.of(0L), "a".repeat(64));
        var invalidApproved = new HeritageVerificationAuditSnapshot(1L, "VERIFIED", List.of(0L), "b".repeat(64));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageHistoryVerification(3L,
                HeritageVerificationAction.VERIFY, invalidDraft, invalidApproved, null));
        verifyNoInteractions(repository, users);
    }

    @Test void missingDisabledActorsAndAuditFailuresPropagate() {
        when(users.findByUsername("reviewer")).thenReturn(Optional.of(new UserSummary(42L, false)));
        assertThrows(IllegalStateException.class, () -> writer.recordHeritageSiteVerification(3L,
                HeritageVerificationAction.VERIFY, draft, approved, null));
        when(users.findByUsername("reviewer")).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> writer.recordHeritageSiteVerification(3L,
                HeritageVerificationAction.VERIFY, draft, approved, null));
        verifyNoInteractions(repository);
        when(users.findByUsername("reviewer")).thenReturn(Optional.of(new UserSummary(42L, true)));
        var failure = new IllegalStateException("insert failed");
        doThrow(failure).when(repository).save(any());
        assertSame(failure, assertThrows(IllegalStateException.class, () -> writer.recordHeritageSiteVerification(3L,
                HeritageVerificationAction.VERIFY, draft, approved, null)));
        verify(repository).save(any());
    }
}
