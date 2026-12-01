package com.qaryati.population.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record VerifyPopulationRequest(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String reviewToken) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported population verification request field");
    }
}
