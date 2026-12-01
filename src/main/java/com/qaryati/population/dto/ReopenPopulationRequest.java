package com.qaryati.population.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReopenPopulationRequest(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String reviewToken,
        @NotBlank String reason) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported population reopen request field");
    }
}
