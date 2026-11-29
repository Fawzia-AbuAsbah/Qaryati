package com.qaryati.heritage;

import com.qaryati.heritage.controller.*;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.service.*;
import com.qaryati.security.config.*;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import com.qaryati.security.service.DatabaseUserDetailsService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC/security slice only; production service is mocked, no datasource/Flyway auto-configuration. */
@WebMvcTest(HeritageVerificationController.class)
@Import({SecurityConfig.class, JwtAuthenticationConverterConfig.class, HeritageVerificationExceptionHandler.class})
class HeritageVerificationControllerTest {
    @Autowired MockMvc mvc;
    @Autowired org.springframework.context.ApplicationContext context;
    @MockitoBean HeritageVerificationService service;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DatabaseUserDetailsService users;
    @MockitoBean LoginRateLimitService rateLimits;
    static final String TOKEN = "a".repeat(64);
    static String base(HeritageVerificationTarget target) { return "/api/v1/" + target.route() + "/3"; }
    static String body(String operation) {
        return "{\"reviewToken\":\"" + TOKEN + "\"" + (operation.equals("reopen") ? ",\"reason\":\"Repair references\"}" : "}");
    }

    @Test void mvcSliceHasNoDatasourceOrFlywayBeans() {
        org.junit.jupiter.api.Assertions.assertArrayEquals(new String[0], context.getBeanNamesForType(javax.sql.DataSource.class, false, false));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new String[0], context.getBeanNamesForType(org.flywaydb.core.Flyway.class, false, false));
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void anonymousIsUnauthorizedAndViewerEditorAreForbidden(HeritageVerificationTarget target) throws Exception {
        for (String operation : List.of("verify", "reopen")) {
            mvc.perform(post(base(target) + "/" + operation).contentType(MediaType.APPLICATION_JSON).content(body(operation)))
                    .andExpect(status().isUnauthorized());
            for (String role : List.of("VIEWER", "EDITOR", "OTHER"))
                mvc.perform(post(base(target) + "/" + operation).with(user("member").roles(role))
                                .contentType(MediaType.APPLICATION_JSON).content(body(operation)))
                        .andExpect(status().isForbidden());
        }
        mvc.perform(get(base(target) + "/review")).andExpect(status().isUnauthorized());
        for (String role : List.of("VIEWER", "EDITOR"))
            mvc.perform(get(base(target) + "/review").with(user("member").roles(role))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void adminAloneCanReviewVerifyAndReopenWithoutCsrf(HeritageVerificationTarget target) throws Exception {
        var response = new HeritageReviewResponse<>(Map.of("id", 3, "verificationStatus", "VERIFIED"), TOKEN);
        doReturn(response).when(service).review(target, 3L);
        doReturn(response).when(service).verify(eq(target), eq(3L), any());
        doReturn(response).when(service).reopen(eq(target), eq(3L), any());
        mvc.perform(get(base(target) + "/review").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.reviewToken").value(TOKEN)).andExpect(jsonPath("$.record.id").value(3));
        for (String operation : List.of("verify", "reopen"))
            mvc.perform(post(base(target) + "/" + operation).with(user("admin").roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(body(operation)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.record.verificationStatus").value("VERIFIED"))
                    .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).review(target, 3L);
        verify(service).verify(target, 3L, new VerifyHeritageRequest(TOKEN));
        verify(service).reopen(target, 3L, new ReopenHeritageRequest(TOKEN, "Repair references"));
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void rejectsMissingMalformedTokensReasonsAndInjectedProtectedFields(HeritageVerificationTarget target) throws Exception {
        for (String operation : List.of("verify", "reopen")) {
            for (String malformed : List.of("{}", "{", "null", body(operation).replace(TOKEN, "bad"),
                    body(operation).replace(TOKEN, "A".repeat(64)), body(operation).replace('}', ',') + "\"sourceIds\":[99]}",
                    body(operation).replace('}', ',') + "\"verificationStatus\":\"VERIFIED\"}"))
                mvc.perform(post(base(target) + "/" + operation).with(user("admin").roles("ADMIN"))
                                .contentType(MediaType.APPLICATION_JSON).content(malformed))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        }
        for (String reason : List.of("", " "))
            mvc.perform(post(base(target) + "/reopen").with(user("admin").roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(body("reopen").replace("Repair references", reason)))
                    .andExpect(status().isBadRequest());
        for (String operation : List.of("review", "verify", "reopen")) {
            var request = operation.equals("review") ? get(base(target).replace("/3", "/invalid") + "/review")
                    : post(base(target).replace("/3", "/invalid") + "/" + operation).contentType(MediaType.APPLICATION_JSON).content(body(operation));
            mvc.perform(request.with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void returnsNotFoundConflictAndSafeAuditFailure(HeritageVerificationTarget target) throws Exception {
        for (HttpStatus status : List.of(HttpStatus.NOT_FOUND, HttpStatus.CONFLICT, HttpStatus.BAD_REQUEST)) {
            doThrow(new ResponseStatusException(status, "Safe message")).when(service).verify(eq(target), eq(3L), any());
            mvc.perform(post(base(target) + "/verify").with(user("admin").roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                    .andExpect(status().is(status.value())).andExpect(jsonPath("$.path").value(base(target) + "/verify"));
        }
        doThrow(new IllegalStateException("private database details")).when(service).verify(eq(target), eq(3L), any());
        mvc.perform(post(base(target) + "/verify").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("verify")))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("Unexpected error"));
    }
}
