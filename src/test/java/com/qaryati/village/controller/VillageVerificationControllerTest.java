package com.qaryati.village.controller;

import com.qaryati.security.config.JwtAuthenticationConverterConfig;
import com.qaryati.security.config.SecurityConfig;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import com.qaryati.security.service.DatabaseUserDetailsService;
import com.qaryati.village.dto.ReopenVillageRequest;
import com.qaryati.village.dto.VerifyVillageRequest;
import com.qaryati.village.dto.VillageResponse;
import com.qaryati.village.dto.VillageReviewResponse;
import com.qaryati.village.entity.VillageStatus;
import com.qaryati.village.service.VillageVerificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC/security slice only; the production service is mocked, no datasource or Flyway beans. */
@WebMvcTest(VillageVerificationController.class)
@Import({SecurityConfig.class, JwtAuthenticationConverterConfig.class, VillageVerificationExceptionHandler.class})
class VillageVerificationControllerTest {
    @Autowired MockMvc mvc;
    @Autowired org.springframework.context.ApplicationContext context;
    @MockitoBean VillageVerificationService service;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DatabaseUserDetailsService users;
    @MockitoBean LoginRateLimitService rateLimits;

    static final String TOKEN = "a".repeat(64);
    static final String BASE = "/api/v1/villages/7";

    static String body(String operation) {
        return "{\"reviewToken\":\"" + TOKEN + "\"" + (operation.equals("reopen") ? ",\"reason\":\"Repair sources\"}" : "}");
    }

    static VillageReviewResponse review(VillageStatus status) {
        return new VillageReviewResponse(new VillageResponse(7L, 3L, null, "دير غسانة", "Deir Ghassana", null,
                "description", null, null, null, null, status, null, null, null), List.of(), List.of(),
                List.of(new VillageReviewResponse.VillageReviewSourceResponse(4L, null)), "b".repeat(64));
    }

    @Test
    void mvcSliceHasNoDatasourceOrFlywayBeans() {
        org.junit.jupiter.api.Assertions.assertArrayEquals(new String[0],
                context.getBeanNamesForType(javax.sql.DataSource.class, false, false));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new String[0],
                context.getBeanNamesForType(org.flywaydb.core.Flyway.class, false, false));
    }

    @Test
    void anonymousIsUnauthorizedAndViewerEditorAreForbidden() throws Exception {
        for (String operation : List.of("verify", "reopen")) {
            mvc.perform(post(BASE + "/" + operation).contentType(MediaType.APPLICATION_JSON).content(body(operation)))
                    .andExpect(status().isUnauthorized());
            for (String role : List.of("VIEWER", "EDITOR", "OTHER"))
                mvc.perform(post(BASE + "/" + operation).with(user("member").roles(role))
                                .contentType(MediaType.APPLICATION_JSON).content(body(operation)))
                        .andExpect(status().isForbidden());
        }
        mvc.perform(get(BASE + "/review")).andExpect(status().isUnauthorized());
        for (String role : List.of("VIEWER", "EDITOR"))
            mvc.perform(get(BASE + "/review").with(user("member").roles(role))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void adminReviewVerifyAndReopenReturnNoStoreEnvelopes() throws Exception {
        when(service.review(7L)).thenReturn(review(VillageStatus.DRAFT));
        when(service.verify(eq(7L), any())).thenReturn(review(VillageStatus.VERIFIED));
        when(service.reopen(eq(7L), any())).thenReturn(review(VillageStatus.DRAFT));
        mvc.perform(get(BASE + "/review").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.village.status").value("DRAFT"))
                .andExpect(jsonPath("$.sources[0].sourceId").value(4))
                .andExpect(jsonPath("$.reviewToken").value("b".repeat(64)));
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.village.status").value("VERIFIED"));
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("reopen")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.village.status").value("DRAFT"));
        verify(service).verify(7L, new VerifyVillageRequest(TOKEN));
        verify(service).reopen(7L, new ReopenVillageRequest(TOKEN, "Repair sources"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"reviewToken\":\"ABC\"}",
            "{\"reviewToken\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"status\":\"VERIFIED\"}",
            "{}", "not json"})
    void malformedVerifyBodiesAreBadRequests(String content) throws Exception {
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid village verification request"));
        verifyNoInteractions(service);
    }

    @Test
    void blankReopenReasonIsABadRequest() throws Exception {
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewToken\":\"" + TOKEN + "\",\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void serviceConflictsAndMissingVillagesKeepTheirStatusAndSafeMessage() throws Exception {
        when(service.verify(eq(7L), any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                "Review token is stale; reload the village before reviewing again"));
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Review token is stale; reload the village before reviewing again"));
        when(service.review(7L)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found"));
        mvc.perform(get(BASE + "/review").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
        when(service.reopen(eq(7L), any())).thenThrow(new IllegalStateException("internal detail"));
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("reopen")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Unexpected error"));
    }
}
