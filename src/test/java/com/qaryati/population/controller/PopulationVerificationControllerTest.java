package com.qaryati.population.controller;

import com.qaryati.population.dto.PopulationRecordResponse;
import com.qaryati.population.dto.PopulationReviewResponse;
import com.qaryati.population.dto.ReopenPopulationRequest;
import com.qaryati.population.dto.VerifyPopulationRequest;
import com.qaryati.population.entity.Methodology;
import com.qaryati.population.entity.VerificationStatus;
import com.qaryati.population.service.PopulationVerificationService;
import com.qaryati.security.config.JwtAuthenticationConverterConfig;
import com.qaryati.security.config.SecurityConfig;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import com.qaryati.security.service.DatabaseUserDetailsService;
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

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC/security slice only; the production service is mocked, no datasource or Flyway beans. */
@WebMvcTest(PopulationVerificationController.class)
@Import({SecurityConfig.class, JwtAuthenticationConverterConfig.class, PopulationVerificationExceptionHandler.class})
class PopulationVerificationControllerTest {
    @Autowired MockMvc mvc;
    @Autowired org.springframework.context.ApplicationContext context;
    @MockitoBean PopulationVerificationService service;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DatabaseUserDetailsService users;
    @MockitoBean LoginRateLimitService rateLimits;

    static final String TOKEN = "a".repeat(64);
    static final String BASE = "/api/v1/population-records/9";

    static String body(String operation) {
        return "{\"reviewToken\":\"" + TOKEN + "\"" + (operation.equals("reopen") ? ",\"reason\":\"Correct the count\"}" : "}");
    }

    static PopulationReviewResponse review(VerificationStatus status) {
        return new PopulationReviewResponse(new PopulationRecordResponse(9L, 7L, 2017, LocalDate.of(2017, 12, 1), 1677,
                Methodology.CENSUS, 4L, null, status, null, null), "b".repeat(64));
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
        when(service.review(9L)).thenReturn(review(VerificationStatus.DRAFT));
        when(service.verify(eq(9L), any())).thenReturn(review(VerificationStatus.VERIFIED));
        when(service.reopen(eq(9L), any())).thenReturn(review(VerificationStatus.DRAFT));
        mvc.perform(get(BASE + "/review").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.record.methodology").value("CENSUS"))
                .andExpect(jsonPath("$.record.verificationStatus").value("DRAFT"))
                .andExpect(jsonPath("$.reviewToken").value("b".repeat(64)));
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.record.verificationStatus").value("VERIFIED"));
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("reopen")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.record.verificationStatus").value("DRAFT"));
        verify(service).verify(9L, new VerifyPopulationRequest(TOKEN));
        verify(service).reopen(9L, new ReopenPopulationRequest(TOKEN, "Correct the count"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"reviewToken\":\"ABC\"}",
            "{\"reviewToken\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\",\"verificationStatus\":\"VERIFIED\"}",
            "{}", "not json"})
    void malformedVerifyBodiesAreBadRequests(String content) throws Exception {
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid population verification request"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"  \"", "null", "\"\""})
    void blankReopenReasonsAreBadRequests(String reason) throws Exception {
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewToken\":\"" + TOKEN + "\",\"reason\":" + reason + "}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void conflictsAndUnexpectedFailuresUseSafeMessages() throws Exception {
        when(service.verify(eq(9L), any())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                "ESTIMATE records require a methodology note before verification"));
        mvc.perform(post(BASE + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("ESTIMATE records require a methodology note before verification"));
        when(service.reopen(eq(9L), any())).thenThrow(new IllegalStateException("internal detail " + TOKEN));
        mvc.perform(post(BASE + "/reopen").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("reopen")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Unexpected error"));
    }
}
