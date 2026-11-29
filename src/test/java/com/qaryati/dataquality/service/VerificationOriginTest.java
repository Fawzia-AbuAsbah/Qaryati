package com.qaryati.dataquality.service;

import com.qaryati.dataquality.dto.CreateVerificationRequest;
import com.qaryati.dataquality.dto.VerificationRecordResponse;
import com.qaryati.dataquality.entity.VerificationRecord;
import com.qaryati.dataquality.enums.VerificationDecision;
import com.qaryati.dataquality.enums.VerificationOrigin;
import com.qaryati.dataquality.repository.VerificationRecordRepository;
import com.qaryati.dataquality.repository.VillageExistsRepository;
import com.qaryati.security.api.UserLookup;
import com.qaryati.security.api.UserSummary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Plain service tests with mocked persistence; no PostgreSQL constraint or rollback is exercised. */
class VerificationOriginTest {
    VerificationRecordRepository repository;
    VillageExistsRepository villages;
    UserLookup users;
    AuditLogService audit;
    VerificationRecordService service;

    @BeforeEach
    void setup() {
        repository = mock(VerificationRecordRepository.class);
        villages = mock(VillageExistsRepository.class);
        users = mock(UserLookup.class);
        audit = mock(AuditLogService.class);
        service = new VerificationRecordService(repository, users, villages, audit);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(users.findByUsername("admin")).thenReturn(Optional.of(new UserSummary(42L, true)));
        when(villages.existsById(7L)).thenReturn(true);
        when(repository.saveAndFlush(any())).thenAnswer(call -> {
            VerificationRecord record = call.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 11L);
            return record;
        });
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @SuppressWarnings("unchecked")
    Map<String, Object> auditAfter(String action) {
        var after = ArgumentCaptor.forClass(Map.class);
        verify(audit).record(eq("VERIFICATION_RECORD"), eq(11L), eq(action), eq(null), after.capture(),
                eq("Verification decision recorded"));
        return after.getValue();
    }

    @ParameterizedTest
    @EnumSource(VerificationDecision.class)
    void manualRequestsAlwaysProduceManualDecisions(VerificationDecision decision) {
        var response = service.createVerification(new CreateVerificationRequest("VILLAGE", 7L, decision, "رأي المراجع"));
        var saved = ArgumentCaptor.forClass(VerificationRecord.class);
        verify(repository).saveAndFlush(saved.capture());
        assertEquals(VerificationOrigin.MANUAL, saved.getValue().getOrigin());
        assertEquals(VerificationOrigin.MANUAL, response.origin());
        assertEquals(decision, response.decision());
        String action = switch (decision) { case VERIFIED -> "VERIFY"; case REJECTED -> "REJECT"; case NEEDS_REVISION -> "UPDATE"; };
        assertEquals(Map.of("entityType", "VILLAGE", "entityId", 7L, "reviewerId", 42L, "decision", decision.name(),
                "origin", "MANUAL"), auditAfter(action));
    }

    @Test
    void manualDecisionsNeverTouchVillageStatus() {
        service.createVerification(new CreateVerificationRequest("VILLAGE", 7L, VerificationDecision.VERIFIED, null));
        // The only village interaction is an existence check; the service has no way to write village status.
        verify(villages).existsById(7L);
        verifyNoMoreInteractions(villages);
        assertTrue(Arrays.stream(VerificationRecordService.class.getDeclaredFields())
                .noneMatch(field -> field.getType().getName().contains(".village.")));
    }

    @Test
    void canonicalVerifyAndReopenProduceCanonicalDecisions() {
        var verified = service.createCanonicalVillageDecision(7L, VerificationDecision.VERIFIED, "Canonical village verification");
        assertEquals(VerificationOrigin.CANONICAL, verified.origin());
        assertEquals(VerificationDecision.VERIFIED, verified.decision());
        assertEquals("CANONICAL", auditAfter("VERIFY").get("origin"));
        clearInvocations(audit, repository);
        var reopened = service.createCanonicalVillageDecision(7L, VerificationDecision.NEEDS_REVISION, "Correct the location");
        assertEquals(VerificationOrigin.CANONICAL, reopened.origin());
        assertEquals(VerificationDecision.NEEDS_REVISION, reopened.decision());
        assertEquals("Correct the location", reopened.reason());
        assertEquals("CANONICAL", auditAfter("UPDATE").get("origin"));
    }

    @Test
    void canonicalPathRejectsDecisionsWithNoCanonicalTransition() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createCanonicalVillageDecision(7L, VerificationDecision.REJECTED, "x"));
        assertThrows(IllegalArgumentException.class, () -> service.createCanonicalVillageDecision(7L, null, "x"));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void actorAndFailurePropagationAreUnchangedForCanonicalDecisions() {
        when(users.findByUsername("admin")).thenReturn(Optional.of(new UserSummary(42L, false)));
        assertThrows(IllegalStateException.class,
                () -> service.createCanonicalVillageDecision(7L, VerificationDecision.VERIFIED, "x"));
        when(users.findByUsername("admin")).thenReturn(Optional.of(new UserSummary(42L, true)));
        doThrow(new IllegalStateException("audit store down")).when(audit).record(any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class,
                () -> service.createCanonicalVillageDecision(7L, VerificationDecision.VERIFIED, "x"));
    }

    @Test
    void recordsCannotBeCreatedWithoutAnOriginAndLegacyRowsStayUnclassified() {
        assertThrows(IllegalArgumentException.class,
                () -> new VerificationRecord("VILLAGE", 7L, 42L, VerificationDecision.VERIFIED, null, null));
        var legacy = new VerificationRecord();
        ReflectionTestUtils.setField(legacy, "entityType", "VILLAGE");
        ReflectionTestUtils.setField(legacy, "entityId", 7L);
        ReflectionTestUtils.setField(legacy, "decision", VerificationDecision.VERIFIED);
        assertNull(VerificationRecordResponse.fromEntity(legacy).origin());
    }

    @Test
    void originIsNotAClientSettableRequestComponent() throws Exception {
        assertTrue(Arrays.stream(CreateVerificationRequest.class.getRecordComponents())
                .noneMatch(component -> component.getName().equalsIgnoreCase("origin")));
        var request = new CreateVerificationRequest("VILLAGE", 7L, VerificationDecision.VERIFIED, null);
        Method anySetter = CreateVerificationRequest.class.getMethod("rejectClientOrigin", String.class, Object.class);
        for (String name : List.of("origin", "ORIGIN", " Origin "))
            assertThrows(java.lang.reflect.InvocationTargetException.class, () -> anySetter.invoke(request, name, "CANONICAL"));
        anySetter.invoke(request, "unrelatedLegacyField", "ignored"); // other unknown fields keep the existing behaviour
    }
}
