package com.qaryati.village.controller;

import com.qaryati.village.dto.ReopenVillageRequest;
import com.qaryati.village.dto.VerifyVillageRequest;
import com.qaryati.village.dto.VillageReviewResponse;
import com.qaryati.village.service.VillageVerificationService;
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

/** ADMIN-only canonical village review; adds no public publication routes. */
@RestController
@RequestMapping("/api/v1/villages")
@PreAuthorize("hasRole('ADMIN')")
public class VillageVerificationController {
    private final VillageVerificationService service;

    public VillageVerificationController(VillageVerificationService service) { this.service = service; }

    @GetMapping("/{id}/review")
    public ResponseEntity<VillageReviewResponse> review(@PathVariable Long id) {
        return response(service.review(id));
    }

    @PostMapping("/{id}/verify")
    public ResponseEntity<VillageReviewResponse> verify(@PathVariable Long id,
            @Valid @RequestBody VerifyVillageRequest request) {
        return response(service.verify(id, request));
    }

    @PostMapping("/{id}/reopen")
    public ResponseEntity<VillageReviewResponse> reopen(@PathVariable Long id,
            @Valid @RequestBody ReopenVillageRequest request) {
        return response(service.reopen(id, request));
    }

    private ResponseEntity<VillageReviewResponse> response(VillageReviewResponse value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
