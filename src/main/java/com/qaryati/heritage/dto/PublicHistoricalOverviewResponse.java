package com.qaryati.heritage.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Anonymous allowlist. Null denotes no VERIFIED overview for an eligible village. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PublicHistoricalOverviewResponse(String overview) {}
