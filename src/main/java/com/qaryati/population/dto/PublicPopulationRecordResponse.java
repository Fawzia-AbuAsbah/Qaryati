package com.qaryati.population.dto;

import java.time.LocalDate;

/** Anonymous population projection; deliberately excludes provenance and editorial metadata. */
public record PublicPopulationRecordResponse(
        Integer referenceYear,
        LocalDate referenceDate,
        Integer populationCount) {}
