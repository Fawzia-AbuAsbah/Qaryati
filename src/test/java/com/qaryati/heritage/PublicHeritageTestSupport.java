package com.qaryati.heritage;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.heritage.service.PublicHeritageService;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Public projection doubles only; never executes repository JPQL or opens a database. */
class PublicHeritageTestSupport {
    enum Section {
        OVERVIEW("historical-overview"), EVENTS("historical-events"), SITES("heritage-sites"), CULTURE("cultural-heritage");
        final String path;
        Section(String path) { this.path = path; }
    }

    static final PublicHistoricalOverviewResponse OVERVIEW = new PublicHistoricalOverviewResponse("Approved overview");
    static final PublicHistoricalEventResponse EVENT = new PublicHistoricalEventResponse("Event", "Approved event",
            null, null, null, DatePrecision.UNKNOWN);
    static final PublicHeritageSiteResponse SITE = new PublicHeritageSiteResponse("Spring", HeritageSiteType.SPRING, null);
    static final PublicCulturalHeritageResponse CULTURE = new PublicCulturalHeritageResponse("Craft", CulturalHeritageType.CRAFT, "Approved culture");

    static Object read(PublicHeritageService service, Section section, Long villageId, int page, int size) {
        return switch (section) {
            case OVERVIEW -> service.getHistoricalOverview(villageId);
            case EVENTS -> service.getHistoricalEvents(villageId, page, size);
            case SITES -> service.getHeritageSites(villageId, page, size);
            case CULTURE -> service.getCulturalHeritage(villageId, page, size);
        };
    }

    static void stubQueries(VillageHistoryRepository histories, HistoricalEventRepository events,
            HeritageSiteRepository sites, CulturalHeritageRepository culture) {
        when(histories.findPublicOverviewByVillageId(anyLong())).thenReturn(Optional.of(OVERVIEW));
        when(events.findPublicEventsByVillageId(anyLong(), any())).thenAnswer(call -> page(EVENT, call.getArgument(1)));
        when(sites.findPublicSitesByVillageId(anyLong(), any())).thenAnswer(call -> page(SITE, call.getArgument(1)));
        when(culture.findPublicCultureByVillageId(anyLong(), any())).thenAnswer(call -> page(CULTURE, call.getArgument(1)));
    }

    private static <T> Page<T> page(T sample, Pageable request) {
        return new PageImpl<>(request.getPageNumber() == 0 ? List.of(sample) : List.of(), request, 1);
    }

    static String recordJson(Section section) {
        return switch (section) {
            case OVERVIEW -> "{\"overview\":\"Approved overview\"}";
            case EVENTS -> "{\"title\":\"Event\",\"description\":\"Approved event\",\"eventDate\":null,\"yearFrom\":null,\"yearTo\":null,\"datePrecision\":\"UNKNOWN\"}";
            case SITES -> "{\"name\":\"Spring\",\"siteType\":\"SPRING\",\"description\":null}";
            case CULTURE -> "{\"name\":\"Craft\",\"heritageType\":\"CRAFT\",\"description\":\"Approved culture\"}";
        };
    }
}
