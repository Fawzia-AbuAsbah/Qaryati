package com.qaryati.population.dto;

/** ADMIN-only review envelope; reviewToken covers every content field of record. */
public record PopulationReviewResponse(PopulationRecordResponse record, String reviewToken) {}
