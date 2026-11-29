package com.qaryati.heritage;

import com.qaryati.dataquality.api.*;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.heritage.service.*;
import com.qaryati.village.api.*;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;

/** Provider doubles only; never creates a Spring Boot context, datasource or EntityManager. */
class HeritageVerificationFixture {
    final VillageHistoryRepository histories = mock(VillageHistoryRepository.class);
    final HistoricalEventRepository events = mock(HistoricalEventRepository.class);
    final HeritageSiteRepository sites = mock(HeritageSiteRepository.class);
    final CulturalHeritageRepository culture = mock(CulturalHeritageRepository.class);
    final VillageHistorySourceLinks historyLinks = mock(VillageHistorySourceLinks.class);
    final EventSourceLinks eventLinks = mock(EventSourceLinks.class);
    final HeritageSiteSourceLinks siteLinks = mock(HeritageSiteSourceLinks.class);
    final CulturalHeritageSourceLinks cultureLinks = mock(CulturalHeritageSourceLinks.class);
    final VillageLookupApi villages = mock(VillageLookupApi.class);
    final SourceLookup sources = mock(SourceLookup.class);
    final AuditWriter audits = mock(AuditWriter.class);
    final HeritageVerificationService service;
    VerifiableHeritage record;

    HeritageVerificationFixture(Validator validator) {
        service = new HeritageVerificationService(histories, events, sites, culture, historyLinks, eventLinks,
                siteLinks, cultureLinks, villages, sources, audits, validator);
        when(villages.findById(1L)).thenReturn(Optional.of(new VillageLookupResult(1L, VillageLookupStatus.VERIFIED, false)));
    }

    VerifiableHeritage prepare(HeritageVerificationTarget target) {
        record = draft(target);
        switch (target) {
            case VILLAGE_HISTORY -> {
                when(histories.findById(3L)).thenReturn(Optional.of((VillageHistory) record));
                when(histories.findByIdForUpdate(3L)).thenReturn(Optional.of((VillageHistory) record));
            }
            case HISTORICAL_EVENT -> {
                when(events.findById(3L)).thenReturn(Optional.of((HistoricalEvent) record));
                when(events.findByIdForUpdate(3L)).thenReturn(Optional.of((HistoricalEvent) record));
            }
            case HERITAGE_SITE -> {
                when(sites.findById(3L)).thenReturn(Optional.of((HeritageSite) record));
                when(sites.findByIdForUpdate(3L)).thenReturn(Optional.of((HeritageSite) record));
            }
            case CULTURAL_HERITAGE -> {
                when(culture.findById(3L)).thenReturn(Optional.of((CulturalHeritage) record));
                when(culture.findByIdForUpdate(3L)).thenReturn(Optional.of((CulturalHeritage) record));
            }
        }
        links(target, List.of(4L, 2L, 4L));
        return record;
    }

    static VerifiableHeritage draft(HeritageVerificationTarget target) {
        VerifiableHeritage result = switch (target) {
            case VILLAGE_HISTORY -> VillageHistory.draft(new VillageHistoryRequest(1L, "Historical overview"));
            case HISTORICAL_EVENT -> HistoricalEvent.draft(new HistoricalEventRequest(1L, "Event title",
                    "Private event description", null, null, null, DatePrecision.UNKNOWN, List.of(2L)));
            case HERITAGE_SITE -> HeritageSite.draft(new HeritageSiteRequest(1L, "Site name", HeritageSiteType.SPRING,
                    null, null, null, "Private condition notes", List.of(2L)));
            case CULTURAL_HERITAGE -> CulturalHeritage.draft(new CulturalHeritageRequest(1L, "Craft name",
                    CulturalHeritageType.CRAFT, "Cultural description"));
        };
        ReflectionTestUtils.setField(result, "id", 3L);
        return result;
    }

    void links(HeritageVerificationTarget target, List<Long> ids) {
        switch (target) {
            case VILLAGE_HISTORY -> when(historyLinks.sourceIds(3L)).thenReturn(ids);
            case HISTORICAL_EVENT -> when(eventLinks.sourceIds(3L)).thenReturn(ids);
            case HERITAGE_SITE -> when(siteLinks.sourceIds(3L)).thenReturn(ids);
            case CULTURAL_HERITAGE -> when(cultureLinks.sourceIds(3L)).thenReturn(ids);
        }
    }

    Object repository(HeritageVerificationTarget target) {
        return switch (target) {
            case VILLAGE_HISTORY -> histories;
            case HISTORICAL_EVENT -> events;
            case HERITAGE_SITE -> sites;
            case CULTURAL_HERITAGE -> culture;
        };
    }

    Object links(HeritageVerificationTarget target) {
        return switch (target) {
            case VILLAGE_HISTORY -> historyLinks;
            case HISTORICAL_EVENT -> eventLinks;
            case HERITAGE_SITE -> siteLinks;
            case CULTURAL_HERITAGE -> cultureLinks;
        };
    }

    String token() { return HeritageReviewTokens.of(record, List.of(2L, 4L)); }

    static Object changedValue(String field) {
        return switch (field) {
            case "id", "villageId" -> 9L;
            case "verificationStatus" -> VerificationStatus.UNDER_REVIEW;
            case "yearFrom" -> 1948;
            case "yearTo" -> 1950;
            case "eventDate" -> java.time.LocalDate.of(1948, 5, 1);
            case "datePrecision" -> DatePrecision.EXACT;
            case "siteType" -> HeritageSiteType.RELIGIOUS;
            case "heritageType" -> CulturalHeritageType.FOOD;
            case "latitude", "longitude" -> new BigDecimal("31.123456");
            default -> "Changed العربية \u0000 value";
        };
    }
}
