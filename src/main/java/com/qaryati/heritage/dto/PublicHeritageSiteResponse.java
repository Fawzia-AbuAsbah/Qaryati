package com.qaryati.heritage.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qaryati.heritage.entity.HeritageSiteType;

/** No coordinates or condition notes. Editorial review must still inspect names/descriptions. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PublicHeritageSiteResponse(String name, HeritageSiteType siteType, String description) {}
