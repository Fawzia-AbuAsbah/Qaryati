package com.qaryati.dataquality.service;

import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.dataquality.api.VillageVerificationAction;
import com.qaryati.dataquality.api.VillageVerificationAuditSnapshot;
import com.qaryati.dataquality.dto.CreateDataConflictRequest;
import com.qaryati.dataquality.dto.CreateVerificationRequest;
import com.qaryati.dataquality.entity.AuditLog;
import com.qaryati.dataquality.entity.DataConflict;
import com.qaryati.dataquality.entity.VillageSource;
import com.qaryati.dataquality.enums.DataConflictStatus;
import com.qaryati.dataquality.enums.VerificationDecision;
import com.qaryati.dataquality.repository.AuditLogRepository;
import com.qaryati.dataquality.repository.DataConflictRepository;
import com.qaryati.dataquality.repository.SourceRepository;
import com.qaryati.dataquality.repository.VillageExistsRepository;
import com.qaryati.dataquality.repository.VillageSourceRepository;
import com.qaryati.security.api.UserLookup;
import com.qaryati.security.api.UserSummary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Mocked repositories only: no PostgreSQL locking, rollback or concurrency is exercised here. */
class VillageVerificationDataQualityTest {
    static final String HASH_A = "a".repeat(64), HASH_B = "b".repeat(64);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    static void admin() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    static VillageVerificationAuditSnapshot snap(String status, List<Long> ids, String hash) {
        return new VillageVerificationAuditSnapshot(status, false, ids, hash);
    }

    // --- Audit writer -------------------------------------------------------------------------

    @Test
    void verifyIsAuditedAsVerifyWithTransitionMetadataAndActor() {
        admin();
        var repository = mock(AuditLogRepository.class);
        var users = mock(UserLookup.class);
        when(users.findByUsername("admin")).thenReturn(Optional.of(new UserSummary(42L, true)));
        var writer = new AuditWriterService(new AuditLogService(repository, users));
        writer.recordVillageVerification(7L, VillageVerificationAction.VERIFY,
                snap("DRAFT", List.of(4L, 2L), HASH_A), snap("VERIFIED", List.of(2L, 4L), HASH_B), null);
        var saved = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).save(saved.capture());
        AuditLog log = saved.getValue();
        assertEquals("VILLAGE", log.getEntityType());
        assertEquals("VERIFY", log.getAction());
        assertEquals(42L, log.getActorUserId());
        assertEquals("admin", log.getActorLabel());
        assertEquals("Village verified", log.getReason());
        assertEquals(Map.of("status", "VERIFIED", "archived", false, "sourceIds", List.of(2L, 4L),
                "reviewedContentHash", HASH_B), log.getAfterData());
        assertEquals(Set.of("status", "archived", "sourceIds", "reviewedContentHash"), log.getBeforeData().keySet());
    }

    @Test
    void reopenIsAuditedAsUpdateWithTheMandatoryReason() {
        var auditLogs = mock(AuditLogService.class);
        new AuditWriterService(auditLogs).recordVillageVerification(7L, VillageVerificationAction.REOPEN,
                snap("VERIFIED", List.of(2L), HASH_A), snap("DRAFT", List.of(2L), HASH_B), "Correct the name");
        verify(auditLogs).record(eq("VILLAGE"), eq(7L), eq("UPDATE"), any(), any(), eq("Correct the name"));
    }

    @ParameterizedTest
    @CsvSource({
            "VERIFY,VERIFIED,VERIFIED,2,",       // must start from DRAFT
            "VERIFY,DRAFT,DRAFT,2,",              // must end VERIFIED
            "VERIFY,DRAFT,VERIFIED,-1,",          // positive source IDs only
            "VERIFY,DRAFT,VERIFIED,0,",           // 0 = no sources
            "REOPEN,DRAFT,DRAFT,2,reason",        // cannot reopen a draft
            "REOPEN,VERIFIED,VERIFIED,2,reason",  // must end DRAFT
            "REOPEN,VERIFIED,DRAFT,2,",           // reason required
    })
    void invalidTransitionsAreRejectedWithoutAnAuditRow(String action, String before, String after, long source,
            String reason) {
        var auditLogs = mock(AuditLogService.class);
        List<Long> ids = source == 0 ? List.of() : List.of(source);
        assertThrows(IllegalArgumentException.class, () -> new AuditWriterService(auditLogs).recordVillageVerification(7L,
                VillageVerificationAction.valueOf(action), snap(before, ids, HASH_A), snap(after, ids, HASH_B), reason));
        verifyNoInteractions(auditLogs);
    }

    @Test
    void archivedOrSourceChangingSnapshotsAreRejected() {
        var auditLogs = mock(AuditLogService.class);
        var writer = new AuditWriterService(auditLogs);
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageVerification(7L, VillageVerificationAction.VERIFY,
                new VillageVerificationAuditSnapshot("DRAFT", true, List.of(2L), HASH_A), snap("VERIFIED", List.of(2L), HASH_B), null));
        assertThrows(IllegalArgumentException.class, () -> writer.recordVillageVerification(7L, VillageVerificationAction.VERIFY,
                snap("DRAFT", List.of(2L), HASH_A), snap("VERIFIED", List.of(3L), HASH_B), null));
        assertThrows(IllegalArgumentException.class, () -> new VillageVerificationAuditSnapshot("DRAFT", false, List.of(), "x"));
        verifyNoInteractions(auditLogs);
    }

    @Test
    void auditPersistenceFailurePropagates() {
        var auditLogs = mock(AuditLogService.class);
        doThrow(new IllegalStateException("audit store down")).when(auditLogs).record(any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> new AuditWriterService(auditLogs).recordVillageVerification(7L,
                VillageVerificationAction.VERIFY, snap("DRAFT", List.of(2L), HASH_A), snap("VERIFIED", List.of(2L), HASH_B), null));
    }

    // --- Verification support port ------------------------------------------------------------

    @Test
    void sourceLinksAreSortedAndConflictCheckCoversOpenAndInReviewOnly() {
        var links = mock(VillageSourceRepository.class);
        var conflicts = mock(DataConflictRepository.class);
        when(links.findByIdVillageId(7L)).thenReturn(List.of(new VillageSource(7L, 9L, "b"), new VillageSource(7L, 2L, null)));
        when(conflicts.existsByEntityTypeAndEntityIdAndStatusIn(eq("VILLAGE"), eq(7L), any())).thenReturn(true);
        var support = new VillageVerificationSupportService(links, conflicts, mock(VerificationRecordService.class));
        assertEquals(List.of(new VillageSourceLink(2L, null), new VillageSourceLink(9L, "b")), support.sourceLinks(7L));
        assertTrue(support.hasUnresolvedConflicts(7L));
        verify(conflicts).existsByEntityTypeAndEntityIdAndStatusIn("VILLAGE", 7L,
                Set.of(DataConflictStatus.OPEN, DataConflictStatus.IN_REVIEW));
        assertThrows(IllegalArgumentException.class, () -> support.sourceLinks(0L));
    }

    @Test
    void canonicalDecisionsUseTheCanonicalDecisionPathWithMatchingDecisions() {
        var records = mock(VerificationRecordService.class);
        var support = new VillageVerificationSupportService(mock(VillageSourceRepository.class),
                mock(DataConflictRepository.class), records);
        support.recordCanonicalDecision(7L, VillageVerificationAction.VERIFY, null);
        support.recordCanonicalDecision(7L, VillageVerificationAction.REOPEN, "Fix location");
        verify(records).createCanonicalVillageDecision(7L, VerificationDecision.VERIFIED,
                VillageVerificationSupportService.CANONICAL_VERIFY_REASON);
        verify(records).createCanonicalVillageDecision(7L, VerificationDecision.NEEDS_REVISION, "Fix location");
        // The canonical port never uses the client-facing (MANUAL) entry point.
        verify(records, never()).createVerification(any());
        assertThrows(IllegalArgumentException.class, () -> support.recordCanonicalDecision(7L, VillageVerificationAction.REOPEN, " "));
        doThrow(new IllegalStateException("Reviewer account is disabled")).when(records)
                .createCanonicalVillageDecision(anyLong(), any(), any());
        assertThrows(IllegalStateException.class, () -> support.recordCanonicalDecision(7L, VillageVerificationAction.VERIFY, null));
    }

    // --- Source-link and conflict-creation locking ---------------------------------------------

    @ParameterizedTest
    @CsvSource({"VERIFIED,false", "UNDER_REVIEW,false", "REJECTED,false", "DRAFT,true", "VERIFIED,true"})
    void sourcesCannotBeLinkedToNonDraftOrArchivedVillages(String status, boolean archived) {
        var villages = mock(VillageExistsRepository.class);
        var links = mock(VillageSourceRepository.class);
        var sources = mock(SourceRepository.class);
        var auditLogs = mock(AuditLogService.class);
        when(villages.lockForUpdate(1L)).thenReturn(Optional.of(new VillageExistsRepository.LockedVillage(status, archived)));
        var service = new VillageSourceService(links, sources, villages, auditLogs);
        assertThrows(IllegalStateException.class, () -> service.linkSourceToVillage(1L, 5L, "note"));
        verify(links, never()).insertIfAbsent(any(), any(), any());
        verifyNoInteractions(sources, auditLogs);
    }

    @Test
    void sourceLinkingLocksTheVillageBeforeAnyOtherCheck() {
        var villages = mock(VillageExistsRepository.class);
        var links = mock(VillageSourceRepository.class);
        var sources = mock(SourceRepository.class);
        when(villages.lockForUpdate(1L)).thenReturn(Optional.of(new VillageExistsRepository.LockedVillage("DRAFT", false)));
        when(sources.existsById(5L)).thenReturn(true);
        when(links.insertIfAbsent(1L, 5L, "note")).thenReturn(1);
        new VillageSourceService(links, sources, villages, mock(AuditLogService.class)).linkSourceToVillage(1L, 5L, "note");
        var order = inOrder(villages, sources, links);
        order.verify(villages).lockForUpdate(1L);
        order.verify(sources).existsById(5L);
        order.verify(links).insertIfAbsent(1L, 5L, "note");
        verify(villages, never()).existsById(anyLong());
    }

    @Test
    void conflictCreationLocksTheVillageAndKeepsItsExistingSemantics() {
        admin();
        var conflicts = mock(DataConflictRepository.class);
        var villages = mock(VillageExistsRepository.class);
        var auditLogs = mock(AuditLogService.class);
        var service = new DataConflictService(conflicts, villages, mock(UserLookup.class), auditLogs);
        var request = new CreateDataConflictRequest("VILLAGE", 7L, "nameEn", List.of(Map.of("value", "a"), Map.of("value", "b")));

        when(villages.lockForUpdate(7L)).thenReturn(Optional.empty());
        assertThrows(NoSuchElementException.class, () -> service.createConflict(request));
        verify(conflicts, never()).saveAndFlush(any());
        verifyNoInteractions(auditLogs);
        clearInvocations(villages, conflicts, auditLogs);

        // Conflicts may still be raised for VERIFIED villages; creation does not change village status.
        when(villages.lockForUpdate(7L)).thenReturn(Optional.of(new VillageExistsRepository.LockedVillage("VERIFIED", false)));
        when(conflicts.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        service.createConflict(request);
        var order = inOrder(villages, conflicts, auditLogs);
        order.verify(villages).lockForUpdate(7L);
        order.verify(conflicts).saveAndFlush(any(DataConflict.class));
        order.verify(auditLogs).record(eq("DATA_CONFLICT"), any(), eq("CREATE"), any(), any(), any());
        verify(villages, never()).existsById(anyLong());
    }
}
