package com.qaryati.heritage;

import com.qaryati.heritage.controller.*;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.heritage.service.*;
import com.qaryati.security.config.*;
import com.qaryati.security.ratelimit.LoginRateLimitService;
import com.qaryati.security.service.DatabaseUserDetailsService;
import com.qaryati.village.api.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import static com.qaryati.heritage.PublicHeritageTestSupport.*;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Production public service and bearer security with projection/parent doubles; no datasource or JPQL execution. */
@WebMvcTest(controllers = {PublicHeritageController.class, HeritageVerificationController.class,
        VillageHistoricalOverviewController.class, HistoricalEventController.class, HeritageSiteController.class,
        CulturalHeritageCrudController.class}, properties = "spring.jackson.default-property-inclusion=non_null")
@Import({PublicHeritageService.class, PublicHeritageExceptionHandler.class, SecurityConfig.class,
        JwtAuthenticationConverterConfig.class})
class PublicHeritageControllerTest {
    static final String BASE = "/api/v1/public/villages/7/";
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;
    @MockitoBean VillageLookupApi villages;
    @MockitoBean VillageHistoryRepository histories;
    @MockitoBean HistoricalEventRepository events;
    @MockitoBean HeritageSiteRepository sites;
    @MockitoBean CulturalHeritageRepository culture;
    @MockitoBean VillageHistoricalOverviewService protectedHistories;
    @MockitoBean HistoricalEventService protectedEvents;
    @MockitoBean HeritageSiteService protectedSites;
    @MockitoBean CulturalHeritageCrudService protectedCulture;
    @MockitoBean HeritageVerificationService verification;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean DatabaseUserDetailsService users;
    @MockitoBean LoginRateLimitService rateLimits;

    @BeforeEach void projectionsForEligibleParent() {
        when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, VillageLookupStatus.VERIFIED, false)));
        stubQueries(histories, events, sites, culture);
    }

    @AfterEach void neverUsesProtectedServicesOrLoginLimiter() {
        verifyNoInteractions(protectedHistories, protectedEvents, protectedSites, protectedCulture, verification, rateLimits);
    }

    String expected(Section section) {
        return section == Section.OVERVIEW ? recordJson(section) : "{\"content\":[" + recordJson(section)
                + "],\"page\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1}";
    }

    @Test void mvcSliceContainsNoDatasourceOrFlyway() {
        assertArrayEquals(new String[0], context.getBeanNamesForType(javax.sql.DataSource.class, false, false));
        assertArrayEquals(new String[0], context.getBeanNamesForType(org.flywaydb.core.Flyway.class, false, false));
    }

    @ParameterizedTest @EnumSource(Section.class)
    void anonymousAndEveryAuthenticatedRoleReceiveIdenticalExactProjection(Section section) throws Exception {
        mvc.perform(get(BASE + section.path)).andExpect(status().isOk()).andExpect(content().json(expected(section), JsonCompareMode.STRICT));
        for (String role : List.of("VIEWER", "EDITOR", "ADMIN"))
            mvc.perform(get(BASE + section.path).with(user("member").roles(role)))
                    .andExpect(status().isOk()).andExpect(content().json(expected(section), JsonCompareMode.STRICT));
        var request = get(BASE + section.path);
        String record = section == Section.OVERVIEW ? "$" : "$.content[0]";
        var response = mvc.perform(request).andExpect(status().isOk());
        for (String field : List.of("id", "villageId", "sourceId", "sourceIds", "citation", "verificationStatus",
                "reviewerId", "reviewerUserId", "audit", "auditLogs", "reviewToken", "reviewedContentHash", "createdAt",
                "updatedAt", "latitude", "longitude", "coordinates", "conditionNotes"))
            response.andExpect(jsonPath(record + "." + field).doesNotExist());
        response.andExpect(jsonPath(record + ".*", hasSize(section == Section.EVENTS ? 6 : section == Section.OVERVIEW ? 1 : 3)));
    }

    @ParameterizedTest @EnumSource(Section.class)
    void hiddenAndMissingParentsShareStructured404AndNeverQueryChildren(Section section) throws Exception {
        when(villages.findById(7L)).thenReturn(Optional.empty());
        mvc.perform(get(BASE + section.path)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Village not found"));
        for (var state : VillageLookupStatus.values()) for (boolean archived : List.of(false, true)) {
            if (state == VillageLookupStatus.VERIFIED && !archived) continue;
            when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, state, archived)));
            mvc.perform(get(BASE + section.path)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.message").value("Village not found"))
                    .andExpect(jsonPath("$.path").value(BASE + section.path)).andExpect(jsonPath("$.timestamp").isNotEmpty());
        }
        verifyNoInteractions(histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(Section.class)
    void invalidIdsHaveStructured400BeforeParentLookup(Section section) throws Exception {
        for (String id : List.of("0", "-1", "not-an-id", "9223372036854775808", "-9223372036854775808"))
            mvc.perform(get("/api/v1/public/villages/" + id + "/" + section.path))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.message").isNotEmpty()).andExpect(jsonPath("$.timestamp").isNotEmpty());
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(Section.class)
    void unsupportedParametersCannotBroadenPublicationOrLeakEditorialData(Section section) throws Exception {
        for (String key : List.of("verificationStatus", "sourceId", "sourceIds", "reviewerId", "sort", "sortDir", "sortBy",
                "villageId", "Page", "unexpected")) for (String value : List.of("", "supplied"))
            mvc.perform(get(BASE + section.path).param(key, value)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        if (section == Section.OVERVIEW) for (String key : List.of("page", "size"))
            mvc.perform(get(BASE + section.path).param(key, "0")).andExpect(status().isBadRequest());
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void blankDefaultsAndDuplicateParameterPolicyAreExplicit(Section section) throws Exception {
        mvc.perform(get(BASE + section.path).param("page", "").param("size", ""))
                .andExpect(status().isOk()).andExpect(content().json(expected(section), JsonCompareMode.STRICT));
        clearInvocations(villages, histories, events, sites, culture);
        for (String parameter : List.of("page", "size")) for (String[] values : List.of(
                new String[]{"0", "0"}, new String[]{"1", "9"}, new String[]{"", "1"}, new String[]{"1", ""}))
            mvc.perform(get(BASE + section.path).param(parameter, values)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void rejectsPaginationBoundariesMalformedNumbersAndOverflowBeforeLookup(Section section) throws Exception {
        for (String query : List.of("page=-1", "size=0", "size=101", "page=1.5", "page=NaN", "page=2147483648",
                "size=2147483648", "page=2147483647&size=2", "page=107374183&size=20"))
            mvc.perform(get(BASE + section.path + "?" + query)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get(BASE + section.path).param("page", " ")).andExpect(status().isBadRequest());
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void acceptsSizeBoundsAndMaximumOffsetAndReturnsActualTotalsOutOfRange(Section section) throws Exception {
        for (int size : List.of(1, 100)) mvc.perform(get(BASE + section.path).param("size", String.valueOf(size)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.size").value(size));
        mvc.perform(get(BASE + section.path).param("page", "2147483647").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page").value(Integer.MAX_VALUE)).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @ParameterizedTest @EnumSource(Section.class)
    void emptyApprovedContentIsNotAHiddenParentError(Section section) throws Exception {
        when(histories.findPublicOverviewByVillageId(7L)).thenReturn(Optional.empty());
        doAnswer(call -> Page.empty(call.getArgument(1))).when(events).findPublicEventsByVillageId(anyLong(), any());
        doAnswer(call -> Page.empty(call.getArgument(1))).when(sites).findPublicSitesByVillageId(anyLong(), any());
        doAnswer(call -> Page.empty(call.getArgument(1))).when(culture).findPublicCultureByVillageId(anyLong(), any());
        String expected = section == Section.OVERVIEW ? "{\"overview\":null}"
                : "{\"content\":[],\"page\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0}";
        mvc.perform(get(BASE + section.path)).andExpect(status().isOk()).andExpect(content().json(expected, JsonCompareMode.STRICT));
    }

    @ParameterizedTest @EnumSource(DatePrecision.class)
    void eventDatesPreservePrecisionAndIsoSerialization(DatePrecision precision) throws Exception {
        var date = precision == DatePrecision.EXACT ? LocalDate.of(1948, 5, 1) : null;
        Integer from = precision == DatePrecision.YEAR || precision == DatePrecision.PERIOD ? 1948 : null;
        Integer to = precision == DatePrecision.PERIOD ? 1950 : null;
        doAnswer(call -> new PageImpl<>(List.of(new PublicHistoricalEventResponse("Event", "Description", date, from, to, precision)),
                call.getArgument(1), 1)).when(events).findPublicEventsByVillageId(anyLong(), any());
        String expected = "{\"content\":[{\"title\":\"Event\",\"description\":\"Description\",\"eventDate\":"
                + (date == null ? "null" : "\"1948-05-01\"") + ",\"yearFrom\":" + from + ",\"yearTo\":" + to
                + ",\"datePrecision\":\"" + precision + "\"}],\"page\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1}";
        mvc.perform(get(BASE + "historical-events")).andExpect(status().isOk()).andExpect(content().json(expected, JsonCompareMode.STRICT));
    }

    @ParameterizedTest @EnumSource(Section.class)
    void invalidBearerTokensStillFailBeforePublicationReads(Section section) throws Exception {
        when(decoder.decode("invalid")).thenThrow(new BadJwtException("private token details"));
        mvc.perform(get(BASE + section.path).header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        verifyNoInteractions(villages, histories, events, sites, culture, users);
    }

    @ParameterizedTest @EnumSource(Section.class)
    void realBearerRoleConversionDoesNotExpandThePublicProjection(Section section) throws Exception {
        var jwt = Jwt.withTokenValue("valid").header("alg", "HS256").subject("member").build();
        when(decoder.decode("valid")).thenReturn(jwt);
        for (String role : List.of("VIEWER", "EDITOR", "ADMIN")) {
            when(users.loadUserByUsername("member")).thenReturn(User.withUsername("member").password("unused").roles(role).build());
            mvc.perform(get(BASE + section.path).header("Authorization", "Bearer valid"))
                    .andExpect(status().isOk()).andExpect(content().json(expected(section), JsonCompareMode.STRICT));
        }
    }

    @ParameterizedTest @EnumSource(Section.class)
    void anonymousAllowlistDoesNotPermitWritesHeadOrNestedPublicEditorialRoutes(Section section) throws Exception {
        for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE, HttpMethod.HEAD))
            mvc.perform(request(method, BASE + section.path)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + section.path + "/3")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + section.path + "/review")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void protectedCrudAndReviewRemainAnonymousDeniedAndAdminOperationsRemainRoleRestricted(HeritageVerificationTarget target) throws Exception {
        String base = "/api/v1/" + target.route();
        for (String path : List.of(base, base + "/3", base + "/3/review"))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (String suffix : List.of("", "/verify", "/reopen"))
            mvc.perform(post(base + "/3" + suffix).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        for (String suffix : List.of("verify", "reopen")) for (String role : List.of("VIEWER", "EDITOR"))
            mvc.perform(post(base + "/3/" + suffix).with(user("member").roles(role)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reviewToken\":\"" + "a".repeat(64) + "\"" + (suffix.equals("reopen") ? ",\"reason\":\"withdraw\"}" : "}")))
                    .andExpect(status().isForbidden());
    }

    @ParameterizedTest @EnumSource(Section.class)
    void infrastructureErrorsDoNotExposeQueryOrEditorialDetails(Section section) throws Exception {
        var failure = new org.springframework.dao.DataAccessResourceFailureException("private source_id=99 SQL details");
        switch (section) {
            case OVERVIEW -> doThrow(failure).when(histories).findPublicOverviewByVillageId(7L);
            case EVENTS -> doThrow(failure).when(events).findPublicEventsByVillageId(eq(7L), any());
            case SITES -> doThrow(failure).when(sites).findPublicSitesByVillageId(eq(7L), any());
            case CULTURE -> doThrow(failure).when(culture).findPublicCultureByVillageId(eq(7L), any());
        }
        mvc.perform(get(BASE + section.path)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Unexpected error")).andExpect(jsonPath("$.path").value(BASE + section.path));
    }
}
