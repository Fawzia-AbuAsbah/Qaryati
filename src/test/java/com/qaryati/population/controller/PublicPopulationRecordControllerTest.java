package com.qaryati.population.controller;

import com.qaryati.common.exception.GlobalExceptionHandler;
import com.qaryati.common.exception.ResourceNotFoundException;
import com.qaryati.population.dto.PublicPopulationRecordPageResponse;
import com.qaryati.population.dto.PublicPopulationRecordResponse;
import com.qaryati.population.service.PublicPopulationRecordService;
import com.qaryati.security.config.JwtAuthenticationConverterConfig;
import com.qaryati.security.config.SecurityConfig;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import com.qaryati.security.service.DatabaseUserDetailsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Isolated anonymous public-contract test; repository eligibility belongs to service tests. */
@WebMvcTest(PublicPopulationRecordController.class)
@Import({SecurityConfig.class, JwtAuthenticationConverterConfig.class, GlobalExceptionHandler.class})
class PublicPopulationRecordControllerTest {
    private static final String BASE = "/api/v1/public/villages/7/population-records";

    @Autowired private MockMvc mvc;
    @MockitoBean private PublicPopulationRecordService service;
    @MockitoBean private JwtDecoder decoder;
    @MockitoBean private DatabaseUserDetailsService users;
    @MockitoBean private LoginRateLimitService rateLimits;

    @Test
    void anonymousReadReturnsOnlyTheApprovedRecordFieldsAndPagination() throws Exception {
        when(service.getByVillageId(7L, 0, 20)).thenReturn(new PublicPopulationRecordPageResponse(List.of(
                new PublicPopulationRecordResponse(2022, LocalDate.of(2022, 6, 1), 1250),
                new PublicPopulationRecordResponse(2020, null, 1100)), 0, 20, 2, 1));

        mvc.perform(get(BASE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.*", hasSize(5)))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].*", hasSize(3)))
                .andExpect(jsonPath("$.content[0].referenceYear").value(2022))
                .andExpect(jsonPath("$.content[0].referenceDate").value("2022-06-01"))
                .andExpect(jsonPath("$.content[0].populationCount").value(1250))
                .andExpect(jsonPath("$.content[0].sourceId").doesNotExist())
                .andExpect(jsonPath("$.content[0].notes").doesNotExist())
                .andExpect(jsonPath("$.content[0].verificationStatus").doesNotExist())
                .andExpect(jsonPath("$.content[0].id").doesNotExist())
                .andExpect(jsonPath("$.page").value(0));
        verify(service).getByVillageId(7L, 0, 20);
        verifyNoInteractions(decoder, users, rateLimits);
    }

    @Test
    void invalidIdsPaginationAndUnexpectedQueriesAreBadRequestWithoutServiceCall() throws Exception {
        when(service.getByVillageId(anyLong(), anyInt(), anyInt()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid public population request"));
        for (String url : List.of(
                "/api/v1/public/villages/0/population-records",
                BASE + "?page=-1", BASE + "?size=0", BASE + "?size=101", BASE + "?sort=id")) {
            mvc.perform(get(url)).andExpect(status().isBadRequest());
        }
        verify(service, times(4)).getByVillageId(anyLong(), anyInt(), anyInt());
    }

    @Test
    void hiddenParentUsesThePublicNotFoundContract() throws Exception {
        when(service.getByVillageId(7L, 0, 20)).thenThrow(new ResourceNotFoundException("Village", 7L));
        mvc.perform(get(BASE)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.path").value(BASE));
        verify(service).getByVillageId(7L, 0, 20);
    }

    @Test
    void protectedPopulationRouteRemainsAnonymousDenied() throws Exception {
        mvc.perform(get("/api/v1/population-records")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
