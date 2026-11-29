package com.qaryati.heritage.controller;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.service.PublicHeritageService;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/public/villages/{villageId}")
public class PublicHeritageController {
    private final PublicHeritageService service;

    public PublicHeritageController(PublicHeritageService service) { this.service = service; }

    @GetMapping("/historical-overview")
    public PublicHistoricalOverviewResponse overview(@PathVariable Long villageId,
            @RequestParam MultiValueMap<String, String> parameters) {
        parameters(parameters, Set.of());
        return service.getHistoricalOverview(villageId);
    }

    @GetMapping("/historical-events")
    public PublicHeritagePageResponse<PublicHistoricalEventResponse> events(@PathVariable Long villageId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam MultiValueMap<String, String> parameters) {
        parameters(parameters, Set.of("page", "size"));
        return service.getHistoricalEvents(villageId, page, size);
    }

    @GetMapping("/heritage-sites")
    public PublicHeritagePageResponse<PublicHeritageSiteResponse> sites(@PathVariable Long villageId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam MultiValueMap<String, String> parameters) {
        parameters(parameters, Set.of("page", "size"));
        return service.getHeritageSites(villageId, page, size);
    }

    @GetMapping("/cultural-heritage")
    public PublicHeritagePageResponse<PublicCulturalHeritageResponse> culture(@PathVariable Long villageId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam MultiValueMap<String, String> parameters) {
        parameters(parameters, Set.of("page", "size"));
        return service.getCulturalHeritage(villageId, page, size);
    }

    private void parameters(MultiValueMap<String, String> parameters, Set<String> allowed) {
        if (!allowed.containsAll(parameters.keySet()) || parameters.values().stream().anyMatch(values -> values.size() != 1))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported or repeated public Heritage query parameter");
    }
}
