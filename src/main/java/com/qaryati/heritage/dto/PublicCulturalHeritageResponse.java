package com.qaryati.heritage.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qaryati.heritage.entity.CulturalHeritageType;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record PublicCulturalHeritageResponse(String name, CulturalHeritageType heritageType, String description) {}
