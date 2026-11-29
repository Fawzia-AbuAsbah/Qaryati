package com.qaryati.village.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record VerifyVillageRequest(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String reviewToken) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported village verification request field");
    }
}
