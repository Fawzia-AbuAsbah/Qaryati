package com.qaryati.heritage.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qaryati.heritage.entity.DatePrecision;
import java.time.LocalDate;

/** Public event content only; editorial review must also inspect sensitive information in free text. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PublicHistoricalEventResponse(String title, String description, LocalDate eventDate,
        Integer yearFrom, Integer yearTo, DatePrecision datePrecision) {}
