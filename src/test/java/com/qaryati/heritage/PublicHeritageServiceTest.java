package com.qaryati.heritage;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.heritage.service.PublicHeritageService;
import com.qaryati.village.api.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.*;
import org.springframework.web.server.ResponseStatusException;
import static com.qaryati.heritage.PublicHeritageTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Provider doubles establish service delegation/order and metadata handling, not actual database filtering. */
class PublicHeritageServiceTest {
    final VillageLookupApi villages = mock(VillageLookupApi.class);
    final VillageHistoryRepository histories = mock(VillageHistoryRepository.class);
    final HistoricalEventRepository events = mock(HistoricalEventRepository.class);
    final HeritageSiteRepository sites = mock(HeritageSiteRepository.class);
    final CulturalHeritageRepository culture = mock(CulturalHeritageRepository.class);
    final PublicHeritageService service = new PublicHeritageService(villages, histories, events, sites, culture);

    @BeforeEach void eligibleParent() {
        when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, VillageLookupStatus.VERIFIED, false)));
    }

    static void status(int expected, Runnable operation) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, operation::run).getStatusCode().value());
    }

    @ParameterizedTest @EnumSource(Section.class)
    void everyRequestChecksTheParentBeforeItsPublicProjectionQuery(Section section) {
        stubQueries(histories, events, sites, culture);
        var result = read(service, section, 7L, 0, 20);
        assertNotNull(result);
        var order = inOrder(villages, histories, events, sites, culture);
        order.verify(villages).findById(7L);
        var requested = PageRequest.of(0, 20, Sort.by("id").ascending());
        switch (section) {
            case OVERVIEW -> { order.verify(histories).findPublicOverviewByVillageId(7L); assertEquals(OVERVIEW, result); }
            case EVENTS -> order.verify(events).findPublicEventsByVillageId(7L, requested);
            case SITES -> order.verify(sites).findPublicSitesByVillageId(7L, requested);
            case CULTURE -> order.verify(culture).findPublicCultureByVillageId(7L, requested);
        }
        order.verifyNoMoreInteractions();
    }

    @ParameterizedTest @EnumSource(Section.class)
    void missingArchivedAndEveryUnverifiedParentAreIndistinguishableBeforeChildQueries(Section section) {
        when(villages.findById(7L)).thenReturn(Optional.empty());
        var absent = assertThrows(ResponseStatusException.class, () -> read(service, section, 7L, 0, 20));
        assertEquals(404, absent.getStatusCode().value());
        for (var state : VillageLookupStatus.values()) for (boolean archived : List.of(false, true)) {
            if (state == VillageLookupStatus.VERIFIED && !archived) continue;
            when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, state, archived)));
            var hidden = assertThrows(ResponseStatusException.class, () -> read(service, section, 7L, 0, 20));
            assertEquals(absent.getStatusCode(), hidden.getStatusCode());
            assertEquals(absent.getReason(), hidden.getReason());
        }
        verifyNoInteractions(histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(Section.class)
    void invalidIdsFailBeforeAnyLookupOrQuery(Section section) {
        for (Long id : Arrays.asList(null, 0L, -1L, Long.MIN_VALUE))
            status(400, () -> read(service, section, id, 0, 20));
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void invalidPaginationAndOffsetOverflowFailBeforeParentLookup(Section section) {
        for (int[] request : List.of(new int[]{-1, 20}, new int[]{0, 0}, new int[]{0, 101},
                new int[]{0, Integer.MIN_VALUE}, new int[]{Integer.MAX_VALUE, 2},
                new int[]{Integer.MAX_VALUE / 20 + 1, 20}))
            status(400, () -> read(service, section, 7L, request[0], request[1]));
        verifyNoInteractions(villages, histories, events, sites, culture);
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void sizeAndOffsetBoundariesAreAcceptedWithLongArithmeticAndIdAscending(Section section) {
        stubQueries(histories, events, sites, culture);
        for (int[] request : List.of(new int[]{0, 1}, new int[]{0, 100}, new int[]{Integer.MAX_VALUE, 1},
                new int[]{Integer.MAX_VALUE / 20, 20})) {
            var page = (PublicHeritagePageResponse<?>) read(service, section, 7L, request[0], request[1]);
            assertEquals(request[0], page.page()); assertEquals(request[1], page.size());
        }
        var captor = ArgumentCaptor.forClass(Pageable.class);
        switch (section) {
            case EVENTS -> verify(events, times(4)).findPublicEventsByVillageId(eq(7L), captor.capture());
            case SITES -> verify(sites, times(4)).findPublicSitesByVillageId(eq(7L), captor.capture());
            case CULTURE -> verify(culture, times(4)).findPublicCultureByVillageId(eq(7L), captor.capture());
            default -> fail("Expected a collection");
        }
        assertTrue(captor.getAllValues().stream().allMatch(p -> p.getSort().equals(Sort.by("id").ascending())));
        assertEquals(Integer.MAX_VALUE, captor.getAllValues().get(2).getOffset());
    }

    @Test void absentApprovedOverviewReturnsTheNullableSingleton() {
        when(histories.findPublicOverviewByVillageId(7L)).thenReturn(Optional.empty());
        assertEquals(new PublicHistoricalOverviewResponse(null), service.getHistoricalOverview(7L));
    }

    @ParameterizedTest @EnumSource(value = Section.class, names = "OVERVIEW", mode = EnumSource.Mode.EXCLUDE)
    void emptyAndOutOfRangePagesRetainRequestedPaginationAndActualTotals(Section section) {
        var request = PageRequest.of(3, 20, Sort.by("id").ascending());
        for (long total : List.of(0L, 21L)) {
            switch (section) {
                case EVENTS -> when(events.findPublicEventsByVillageId(7L, request)).thenReturn(new PageImpl<>(List.of(), request, total));
                case SITES -> when(sites.findPublicSitesByVillageId(7L, request)).thenReturn(new PageImpl<>(List.of(), request, total));
                case CULTURE -> when(culture.findPublicCultureByVillageId(7L, request)).thenReturn(new PageImpl<>(List.of(), request, total));
                default -> fail("Expected a collection");
            }
            var result = (PublicHeritagePageResponse<?>) read(service, section, 7L, 3, 20);
            assertEquals(List.of(), result.content()); assertEquals(3, result.page()); assertEquals(20, result.size());
            assertEquals(total, result.totalElements()); assertEquals(total == 0 ? 0 : 2, result.totalPages());
        }
    }

    @Test void pageEnvelopeDefensivelyCopiesContentWithoutDroppingNullableFields() {
        var content = new ArrayList<>(List.of(SITE));
        var page = new PublicHeritagePageResponse<>(content, 0, 20, 1, 1);
        content.clear();
        assertEquals(List.of(SITE), page.content()); assertNull(page.content().getFirst().description());
        assertThrows(UnsupportedOperationException.class, () -> page.content().clear());
    }
}
