package com.qaryati.dataquality.service;

import com.qaryati.dataquality.api.PopulationVerificationAction;
import com.qaryati.dataquality.api.PopulationVerificationAuditSnapshot;
import com.qaryati.dataquality.entity.AuditLog;
import com.qaryati.dataquality.repository.AuditLogRepository;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Mocked persistence only: no PostgreSQL rollback or concurrency is exercised. */
class PopulationVerificationAuditTest {
    static final String HASH_A = "a".repeat(64), HASH_B = "b".repeat(64);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    static PopulationVerificationAuditSnapshot snap(String status) {
        return new PopulationVerificationAuditSnapshot(7L, 4L, status, status.equals("DRAFT") ? HASH_A : HASH_B);
    }

    @Test
    void verifyIsAuditedWithTheAuthenticatedDatabaseActorAndMinimalMetadata() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        var repository = mock(AuditLogRepository.class);
        var users = mock(UserLookup.class);
        when(users.findByUsername("admin")).thenReturn(Optional.of(new UserSummary(42L, true)));
        new AuditWriterService(new AuditLogService(repository, users)).recordPopulationVerification(9L,
                PopulationVerificationAction.VERIFY, snap("DRAFT"), snap("VERIFIED"), null);
        var saved = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).save(saved.capture());
        AuditLog log = saved.getValue();
        assertEquals("POPULATION_RECORD", log.getEntityType());
        assertEquals(9L, log.getEntityId());
        assertEquals("VERIFY", log.getAction());
        assertEquals(42L, log.getActorUserId());
        assertEquals("admin", log.getActorLabel());
        assertEquals("Population record verified", log.getReason());
        assertEquals(Map.of("villageId", 7L, "sourceId", 4L, "verificationStatus", "VERIFIED", "reviewedContentHash", HASH_B),
                log.getAfterData());
        assertEquals(Map.of("villageId", 7L, "sourceId", 4L, "verificationStatus", "DRAFT", "reviewedContentHash", HASH_A),
                log.getBeforeData());
    }

    @Test
    void disabledOrUnknownActorsAreRejected() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "ghost", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        var repository = mock(AuditLogRepository.class);
        var users = mock(UserLookup.class);
        when(users.findByUsername("ghost")).thenReturn(Optional.empty());
        var writer = new AuditWriterService(new AuditLogService(repository, users));
        assertThrows(RuntimeException.class, () -> writer.recordPopulationVerification(9L,
                PopulationVerificationAction.VERIFY, snap("DRAFT"), snap("VERIFIED"), null));
        verify(repository, never()).save(any());
    }

    @Test
    void reopenIsAuditedAsUpdateWithTheMandatoryReason() {
        var auditLogs = mock(AuditLogService.class);
        new AuditWriterService(auditLogs).recordPopulationVerification(9L, PopulationVerificationAction.REOPEN,
                snap("DISPUTED"), snap("DRAFT"), "Census and projection were mixed up");
        verify(auditLogs).record(eq("POPULATION_RECORD"), eq(9L), eq("UPDATE"), any(), any(),
                eq("Census and projection were mixed up"));
    }

    @ParameterizedTest
    @CsvSource({
            "VERIFY,VERIFIED,VERIFIED,",
            "VERIFY,DRAFT,DRAFT,",
            "REOPEN,DRAFT,DRAFT,reason",
            "REOPEN,VERIFIED,VERIFIED,reason",
            "REOPEN,VERIFIED,DRAFT,",
    })
    void invalidTransitionsAreRejectedWithoutAnAuditRow(String action, String before, String after, String reason) {
        var auditLogs = mock(AuditLogService.class);
        assertThrows(IllegalArgumentException.class, () -> new AuditWriterService(auditLogs).recordPopulationVerification(9L,
                PopulationVerificationAction.valueOf(action), snap(before), snap(after), reason));
        verifyNoInteractions(auditLogs);
    }

    @Test
    void identityChangesAndInvalidSnapshotsAreRejected() {
        var auditLogs = mock(AuditLogService.class);
        var writer = new AuditWriterService(auditLogs);
        assertThrows(IllegalArgumentException.class, () -> writer.recordPopulationVerification(9L, PopulationVerificationAction.VERIFY,
                snap("DRAFT"), new PopulationVerificationAuditSnapshot(7L, 5L, "VERIFIED", HASH_B), null));
        assertThrows(IllegalArgumentException.class, () -> writer.recordPopulationVerification(9L, PopulationVerificationAction.VERIFY,
                snap("DRAFT"), new PopulationVerificationAuditSnapshot(8L, 4L, "VERIFIED", HASH_B), null));
        assertThrows(IllegalArgumentException.class, () -> new PopulationVerificationAuditSnapshot(0L, 4L, "DRAFT", HASH_A));
        assertThrows(IllegalArgumentException.class, () -> new PopulationVerificationAuditSnapshot(7L, 4L, "ARCHIVED", HASH_A));
        assertThrows(IllegalArgumentException.class, () -> new PopulationVerificationAuditSnapshot(7L, 4L, "DRAFT", "x"));
        verifyNoInteractions(auditLogs);
    }

    @Test
    void auditPersistenceFailurePropagates() {
        var auditLogs = mock(AuditLogService.class);
        doThrow(new IllegalStateException("audit store down")).when(auditLogs).record(any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> new AuditWriterService(auditLogs).recordPopulationVerification(9L,
                PopulationVerificationAction.VERIFY, snap("DRAFT"), snap("VERIFIED"), null));
    }
}
