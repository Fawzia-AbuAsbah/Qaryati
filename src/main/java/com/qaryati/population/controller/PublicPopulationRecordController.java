package com.qaryati.population.controller;

import com.qaryati.population.dto.PublicPopulationRecordPageResponse;
import com.qaryati.population.service.PublicPopulationRecordService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.Map;
import java.util.Set;

/** Exact anonymous route; protected PopulationRecordController remains unchanged. */
@RestController
@RequestMapping("/api/v1/public/villages")
public class PublicPopulationRecordController {
    private static final Set<String> PARAMETERS = Set.of("page", "size");

    private final PublicPopulationRecordService service;

    public PublicPopulationRecordController(PublicPopulationRecordService service) {
        this.service = service;
    }

    @GetMapping("/{villageId}/population-records")
    public PublicPopulationRecordPageResponse getByVillageId(
            @PathVariable Long villageId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam Map<String, String> parameters) {
        if (!PARAMETERS.containsAll(parameters.keySet())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported public population query parameter");
        }
        return service.getByVillageId(villageId, page, size);
    }
}
