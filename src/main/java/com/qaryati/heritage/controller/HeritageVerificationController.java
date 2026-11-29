package com.qaryati.heritage.controller;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.service.HeritageVerificationService;
import com.qaryati.heritage.service.HeritageVerificationTarget;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Exact protected module bases only; adds no public publication routes. */
@RestController
@RequestMapping("/api/v1/{module:village-historical-overviews|historical-events|heritage-sites|cultural-heritage}")
@PreAuthorize("hasRole('ADMIN')")
public class HeritageVerificationController {
    private final HeritageVerificationService service;

    public HeritageVerificationController(HeritageVerificationService service) { this.service = service; }

    @GetMapping("/{id}/review")
    public ResponseEntity<HeritageReviewResponse<?>> review(@PathVariable String module, @PathVariable Long id) {
        return response(service.review(HeritageVerificationTarget.fromRoute(module), id));
    }

    @PostMapping("/{id}/verify")
    public ResponseEntity<HeritageReviewResponse<?>> verify(@PathVariable String module, @PathVariable Long id,
            @Valid @RequestBody VerifyHeritageRequest request) {
        return response(service.verify(HeritageVerificationTarget.fromRoute(module), id, request));
    }

    @PostMapping("/{id}/reopen")
    public ResponseEntity<HeritageReviewResponse<?>> reopen(@PathVariable String module, @PathVariable Long id,
            @Valid @RequestBody ReopenHeritageRequest request) {
        return response(service.reopen(HeritageVerificationTarget.fromRoute(module), id, request));
    }

    private ResponseEntity<HeritageReviewResponse<?>> response(HeritageReviewResponse<?> value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
