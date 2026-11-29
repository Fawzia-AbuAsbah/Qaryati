package com.qaryati.population.controller;

import com.qaryati.population.dto.PopulationReviewResponse;
import com.qaryati.population.dto.ReopenPopulationRequest;
import com.qaryati.population.dto.VerifyPopulationRequest;
import com.qaryati.population.service.PopulationVerificationService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN-only canonical population review; adds no public publication routes. */
@RestController
@RequestMapping("/api/v1/population-records")
@PreAuthorize("hasRole('ADMIN')")
public class PopulationVerificationController {
    private final PopulationVerificationService service;

    public PopulationVerificationController(PopulationVerificationService service) { this.service = service; }

    @GetMapping("/{id}/review")
    public ResponseEntity<PopulationReviewResponse> review(@PathVariable Long id) {
        return response(service.review(id));
    }

    @PostMapping("/{id}/verify")
    public ResponseEntity<PopulationReviewResponse> verify(@PathVariable Long id,
            @Valid @RequestBody VerifyPopulationRequest request) {
        return response(service.verify(id, request));
    }

    @PostMapping("/{id}/reopen")
    public ResponseEntity<PopulationReviewResponse> reopen(@PathVariable Long id,
            @Valid @RequestBody ReopenPopulationRequest request) {
        return response(service.reopen(id, request));
    }

    private ResponseEntity<PopulationReviewResponse> response(PopulationReviewResponse value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
