package com.qaryati.heritage.service;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.repository.*;
import com.qaryati.village.api.VillageLookupApi;
import com.qaryati.village.api.VillageLookupStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Independent anonymous read model. Parent eligibility, projection queries and counts share one
 * transaction snapshot. Parent/child changes after that snapshot affect subsequent requests.
 * No cross-request pagination snapshot or lock guarantee is provided. Free text requires editorial review.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PublicHeritageService {
    private static final Sort PUBLIC_ORDER = Sort.by("id").ascending();
    private final VillageLookupApi villages;
    private final VillageHistoryRepository histories;
    private final HistoricalEventRepository events;
    private final HeritageSiteRepository sites;
    private final CulturalHeritageRepository culture;

    public PublicHeritageService(VillageLookupApi villages, VillageHistoryRepository histories,
            HistoricalEventRepository events, HeritageSiteRepository sites, CulturalHeritageRepository culture) {
        this.villages = villages; this.histories = histories; this.events = events;
        this.sites = sites; this.culture = culture;
    }

    public PublicHistoricalOverviewResponse getHistoricalOverview(Long villageId) {
        eligibleVillage(villageId);
        return histories.findPublicOverviewByVillageId(villageId)
                .orElseGet(() -> new PublicHistoricalOverviewResponse(null));
    }

    public PublicHeritagePageResponse<PublicHistoricalEventResponse> getHistoricalEvents(Long villageId, int page, int size) {
        var pageable = eligiblePage(villageId, page, size);
        return response(events.findPublicEventsByVillageId(villageId, pageable));
    }

    public PublicHeritagePageResponse<PublicHeritageSiteResponse> getHeritageSites(Long villageId, int page, int size) {
        var pageable = eligiblePage(villageId, page, size);
        return response(sites.findPublicSitesByVillageId(villageId, pageable));
    }

    public PublicHeritagePageResponse<PublicCulturalHeritageResponse> getCulturalHeritage(Long villageId, int page, int size) {
        var pageable = eligiblePage(villageId, page, size);
        return response(culture.findPublicCultureByVillageId(villageId, pageable));
    }

    private Pageable eligiblePage(Long villageId, int page, int size) {
        validVillageId(villageId);
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination");
        eligibleVillage(villageId);
        return PageRequest.of(page, size, PUBLIC_ORDER);
    }

    private void eligibleVillage(Long villageId) {
        validVillageId(villageId);
        var village = villages.findById(villageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found"));
        if (village.archived() || village.status() != VillageLookupStatus.VERIFIED)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Village not found");
    }

    private void validVillageId(Long villageId) {
        if (villageId == null || villageId <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Village ID must be positive");
    }

    private <T> PublicHeritagePageResponse<T> response(Page<T> result) {
        return new PublicHeritagePageResponse<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
