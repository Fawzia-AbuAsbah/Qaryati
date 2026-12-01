package com.qaryati.dataquality.controller;

import com.qaryati.dataquality.entity.DataConflict;
import com.qaryati.dataquality.exception.DataQualityExceptionHandler;
import com.qaryati.dataquality.repository.DataConflictRepository;
import com.qaryati.dataquality.repository.VillageExistsRepository;
import com.qaryati.dataquality.service.AuditLogService;
import com.qaryati.dataquality.service.DataConflictService;
import com.qaryati.security.api.UserLookup;
import com.qaryati.security.api.UserSummary;
import com.qaryati.security.config.SecurityConfig;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DataConflictController.class)
@Import({DataConflictService.class, DataQualityExceptionHandler.class, SecurityConfig.class})
class DataConflictAuthorizationTest {
    private static final String BASE = "/api/v1/data-conflicts";
    private static final String FOR_VILLAGE = BASE + "?entityType=VILLAGE&entityId=7";

    @Autowired MockMvc mvc;
    @MockitoBean DataConflictRepository conflicts;
    @MockitoBean VillageExistsRepository villages;
    @MockitoBean UserLookup users;
    @MockitoBean AuditLogService audits;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean JwtAuthenticationConverter converter;
    @MockitoBean LoginRateLimitService rateLimits;

    @Test
    void anonymousReadIsDeniedBeforeAnyRepositoryCall() throws Exception {
        mvc.perform(get(FOR_VILLAGE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(conflicts, villages, users, audits);
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCanReadVillageConflicts() throws Exception {
        mvc.perform(get(FOR_VILLAGE)).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        verify(conflicts).findByEntityTypeAndEntityIdOrderByCreatedAtDesc("VILLAGE", 7L);
        verifyNoInteractions(villages, users, audits);
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerCannotOpenConflictsOrReadTheReviewQueue() throws Exception {
        mvc.perform(get(BASE + "/status/OPEN")).andExpect(status().isForbidden());
        mvc.perform(post(BASE).contentType("application/json").content("""
                {"entityType":"VILLAGE","entityId":7,"fieldName":"example",
                 "conflictingValues":[{"value":"first"},{"value":"second"}]}
                """)).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(conflicts, villages, users, audits);
    }

    @ParameterizedTest
    @ValueSource(strings = {"VIEWER", "EDITOR"})
    void onlyAdminCanReviewOrResolve(String role) throws Exception {
        var principal = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user("review-test").roles(role);
        mvc.perform(patch(BASE + "/9/review").with(principal)).andExpect(status().isForbidden());
        mvc.perform(patch(BASE + "/9/resolve").with(principal)
                        .contentType("application/json").content("{\"resolutionNotes\":\"Checked\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(conflicts, villages, users, audits);
    }

    @Test
    @WithMockUser(username = "review-test", roles = "ADMIN")
    void adminMovesConflictThroughReviewAndResolutionWithAudits() throws Exception {
        var claims = List.<Map<String, Object>>of(Map.of("value", "first"), Map.of("value", "second"));
        var conflict = new DataConflict("VILLAGE", 7L, "example", claims);
        ReflectionTestUtils.setField(conflict, "id", 9L);
        when(conflicts.findByIdForUpdate(9L)).thenReturn(Optional.of(conflict));
        when(conflicts.saveAndFlush(conflict)).thenReturn(conflict);
        when(users.findByUsername("review-test")).thenReturn(Optional.of(new UserSummary(42L, true)));

        mvc.perform(patch(BASE + "/9/resolve").contentType("application/json")
                        .content("{\"resolutionNotes\":\"Checked\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch(BASE + "/9/review")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW"));
        mvc.perform(patch(BASE + "/9/resolve").contentType("application/json")
                        .content("{\"resolutionNotes\":\"Checked\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedBy").value(42))
                .andExpect(jsonPath("$.conflictingValues[0].value").value("first"))
                .andExpect(jsonPath("$.conflictingValues[1].value").value("second"));

        verify(conflicts, times(2)).saveAndFlush(conflict);
        verify(audits).record(eq("DATA_CONFLICT"), eq(9L), eq("UPDATE"),
                argThat(before -> "IN_REVIEW".equals(before.get("status"))),
                argThat(after -> "RESOLVED".equals(after.get("status"))), eq("Conflict resolved"));
        verifyNoInteractions(villages);
    }
}
