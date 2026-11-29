package com.qaryati.village.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReopenVillageRequest(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String reviewToken,
        @NotBlank String reason) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported village reopen request field");
    }
}
