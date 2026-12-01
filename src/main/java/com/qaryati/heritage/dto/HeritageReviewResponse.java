package com.qaryati.heritage.dto;

/** ADMIN-only envelope; the nested record retains its existing protected DTO contract. */
public record HeritageReviewResponse<T>(T record, String reviewToken) {}
