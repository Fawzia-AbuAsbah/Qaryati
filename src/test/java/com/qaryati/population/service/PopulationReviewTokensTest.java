package com.qaryati.population.service;

import com.qaryati.population.entity.Methodology;
import com.qaryati.population.entity.PopulationRecord;
import com.qaryati.population.entity.VerificationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class PopulationReviewTokensTest {
    static PopulationRecord record() {
        var value = new PopulationRecord(7L, 2017, LocalDate.of(2017, 12, 1), 1677, Methodology.ESTIMATE, 4L, "note");
        ReflectionTestUtils.setField(value, "id", 9L);
        ReflectionTestUtils.setField(value, "verificationStatus", VerificationStatus.DRAFT);
        return value;
    }

    @Test
    void tokenIsDeterministicLowercaseSha256() {
        String token = PopulationReviewTokens.of(record());
        assertTrue(token.matches("[0-9a-f]{64}"));
        assertEquals(token, PopulationReviewTokens.of(record()));
    }

    @Test
    void timestampsAreNotCovered() {
        var value = record();
        String before = PopulationReviewTokens.of(value);
        ReflectionTestUtils.setField(value, "createdAt", Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(value, "updatedAt", Instant.parse("2026-02-01T00:00:00Z"));
        assertEquals(before, PopulationReviewTokens.of(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "villageId", "status", "year", "date", "count", "methodology", "source", "notes", "nullNotes"})
    void everyCoveredFieldChangesTheToken(String field) {
        var value = record();
        String before = PopulationReviewTokens.of(value);
        switch (field) {
            case "id" -> ReflectionTestUtils.setField(value, "id", 10L);
            case "villageId" -> ReflectionTestUtils.setField(value, "villageId", 8L);
            case "status" -> ReflectionTestUtils.setField(value, "verificationStatus", VerificationStatus.VERIFIED);
            case "year" -> ReflectionTestUtils.setField(value, "referenceYear", 2018);
            case "date" -> ReflectionTestUtils.setField(value, "referenceDate", null);
            case "count" -> ReflectionTestUtils.setField(value, "populationCount", 1678);
            case "methodology" -> ReflectionTestUtils.setField(value, "methodology", Methodology.CENSUS);
            case "source" -> ReflectionTestUtils.setField(value, "sourceId", 5L);
            case "notes" -> ReflectionTestUtils.setField(value, "notes", "note ");
            default -> ReflectionTestUtils.setField(value, "notes", null);
        }
        assertNotEquals(before, PopulationReviewTokens.of(value));
    }

    @Test
    void emptyAndNullNotesAreDistinct() {
        var value = record();
        ReflectionTestUtils.setField(value, "notes", "");
        String empty = PopulationReviewTokens.of(value);
        ReflectionTestUtils.setField(value, "notes", null);
        assertNotEquals(empty, PopulationReviewTokens.of(value));
    }
}
