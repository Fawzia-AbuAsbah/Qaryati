package com.qaryati.heritage;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.VerificationStatus;
import com.qaryati.heritage.service.*;
import com.qaryati.village.api.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import static com.qaryati.heritage.PublicHeritageTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Actual verification/public services over a shared entity and cooperative predicate doubles.
 * This demonstrates application wiring and status policy, not execution of the repository JPQL.
 */
class PublicHeritagePublicationTest {
    static ValidatorFactory validation;
    @BeforeAll static void open() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void close() { validation.close(); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    static Section section(HeritageVerificationTarget target) {
        return switch (target) {
            case VILLAGE_HISTORY -> Section.OVERVIEW;
            case HISTORICAL_EVENT -> Section.EVENTS;
            case HERITAGE_SITE -> Section.SITES;
            case CULTURAL_HERITAGE -> Section.CULTURE;
        };
    }

    void predicateDoubles(HeritageVerificationFixture fixture) {
        when(fixture.histories.findPublicOverviewByVillageId(anyLong())).thenAnswer(call -> visible(fixture)
                ? Optional.of(OVERVIEW) : Optional.empty());
        when(fixture.events.findPublicEventsByVillageId(anyLong(), any())).thenAnswer(call ->
                new PageImpl<>(visible(fixture) ? List.of(EVENT) : List.of(), call.getArgument(1), visible(fixture) ? 1 : 0));
        when(fixture.sites.findPublicSitesByVillageId(anyLong(), any())).thenAnswer(call ->
                new PageImpl<>(visible(fixture) ? List.of(SITE) : List.of(), call.getArgument(1), visible(fixture) ? 1 : 0));
        when(fixture.culture.findPublicCultureByVillageId(anyLong(), any())).thenAnswer(call ->
                new PageImpl<>(visible(fixture) ? List.of(CULTURE) : List.of(), call.getArgument(1), visible(fixture) ? 1 : 0));
    }

    boolean visible(HeritageVerificationFixture fixture) { return fixture.record.getVerificationStatus() == VerificationStatus.VERIFIED; }
    boolean visible(Object response) {
        return response instanceof PublicHistoricalOverviewResponse overview ? overview.overview() != null
                : !((PublicHeritagePageResponse<?>) response).content().isEmpty();
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void approvalPublishesAndReopenWithdrawsWithoutChangingTheParent(HeritageVerificationTarget target) {
        var fixture = new HeritageVerificationFixture(validation.getValidator());
        fixture.prepare(target); predicateDoubles(fixture);
        var publicService = new PublicHeritageService(fixture.villages, fixture.histories, fixture.events, fixture.sites, fixture.culture);
        assertFalse(visible(read(publicService, section(target), 1L, 0, 20)));
        HeritageVerificationServiceTest.role("ADMIN");
        fixture.service.verify(target, 3L, new VerifyHeritageRequest(fixture.token()));
        assertTrue(visible(read(publicService, section(target), 1L, 0, 20)));
        fixture.service.reopen(target, 3L, new ReopenHeritageRequest(fixture.token(), "Withdraw for revision"));
        assertFalse(visible(read(publicService, section(target), 1L, 0, 20)));
        assertEquals(VerificationStatus.DRAFT, fixture.record.getVerificationStatus());
        assertEquals(new VillageLookupResult(1L, VillageLookupStatus.VERIFIED, false), fixture.villages.findById(1L).orElseThrow());
    }

    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void onlyVerifiedChildrenAreEligibleAndParentChangesAlwaysOverrideApproval(HeritageVerificationTarget target) {
        var fixture = new HeritageVerificationFixture(validation.getValidator());
        fixture.prepare(target); predicateDoubles(fixture);
        var publicService = new PublicHeritageService(fixture.villages, fixture.histories, fixture.events, fixture.sites, fixture.culture);
        for (var state : VerificationStatus.values()) {
            ReflectionTestUtils.setField(fixture.record, "verificationStatus", state);
            assertEquals(state == VerificationStatus.VERIFIED, visible(read(publicService, section(target), 1L, 0, 20)));
        }
        ReflectionTestUtils.setField(fixture.record, "verificationStatus", VerificationStatus.VERIFIED);
        when(fixture.villages.findById(1L)).thenReturn(Optional.of(new VillageLookupResult(1L, VillageLookupStatus.VERIFIED, true)));
        PublicHeritageServiceTest.status(404, () -> read(publicService, section(target), 1L, 0, 20));
        when(fixture.villages.findById(1L)).thenReturn(Optional.of(new VillageLookupResult(1L, VillageLookupStatus.DRAFT, false)));
        PublicHeritageServiceTest.status(404, () -> read(publicService, section(target), 1L, 0, 20));
        verifyNoInteractions(fixture.audits, fixture.sources);
    }
}
