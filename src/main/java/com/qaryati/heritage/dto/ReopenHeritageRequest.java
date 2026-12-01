package com.qaryati.heritage.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReopenHeritageRequest(@NotNull @Pattern(regexp = "[0-9a-f]{64}") String reviewToken,
        @NotBlank String reason) {
    @com.fasterxml.jackson.annotation.JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported reopen request field");
    }
}
