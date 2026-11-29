package com.qaryati.heritage;

import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.service.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class HeritageReviewTokensTest {
    @ParameterizedTest @EnumSource(HeritageVerificationTarget.class)
    void deterministicAcrossSourceOrderingDuplicatesAndSeparateInstances(HeritageVerificationTarget target) {
        var a = HeritageVerificationFixture.draft(target);
        var b = HeritageVerificationFixture.draft(target);
        String hash = HeritageReviewTokens.of(a, List.of(4L, 2L, 4L));
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertEquals(hash, HeritageReviewTokens.of(b, List.of(2L, 4L)));
        assertNotEquals(hash, HeritageReviewTokens.of(a, List.of(2L)));
        assertNotEquals(hash, HeritageReviewTokens.of(a, List.of()));
    }

    static Stream<Arguments> fields() {
        return Stream.of(HeritageVerificationTarget.values()).flatMap(target -> {
            List<String> fields = switch (target) {
                case VILLAGE_HISTORY -> List.of("id", "villageId", "verificationStatus", "overview");
                case HISTORICAL_EVENT -> List.of("id", "villageId", "verificationStatus", "title", "description",
                        "eventDate", "yearFrom", "yearTo", "datePrecision");
                case HERITAGE_SITE -> List.of("id", "villageId", "verificationStatus", "name", "siteType",
                        "description", "latitude", "longitude", "conditionNotes");
                case CULTURAL_HERITAGE -> List.of("id", "villageId", "verificationStatus", "name", "heritageType", "description");
            };
            return fields.stream().map(field -> Arguments.of(target, field));
        });
    }

    @ParameterizedTest @MethodSource("fields")
    void everyIdentityStatusAndEditableFieldChangesTheToken(HeritageVerificationTarget target, String field) {
        var record = HeritageVerificationFixture.draft(target);
        String before = HeritageReviewTokens.of(record, List.of(2L));
        ReflectionTestUtils.setField(record, field, HeritageVerificationFixture.changedValue(field));
        assertNotEquals(before, HeritageReviewTokens.of(record, List.of(2L)), field);
    }

    @Test void nullEmptyLiteralNullAndFieldBoundariesAreDistinct() {
        var record = HeritageVerificationFixture.draft(HeritageVerificationTarget.HERITAGE_SITE);
        String absent = HeritageReviewTokens.of(record, List.of());
        ReflectionTestUtils.setField(record, "description", "");
        String empty = HeritageReviewTokens.of(record, List.of());
        ReflectionTestUtils.setField(record, "description", "null");
        String literal = HeritageReviewTokens.of(record, List.of());
        assertEquals(3, java.util.Set.of(absent, empty, literal).size());
        ReflectionTestUtils.setField(record, "name", "ab");
        ReflectionTestUtils.setField(record, "description", "c");
        String left = HeritageReviewTokens.of(record, List.of());
        ReflectionTestUtils.setField(record, "name", "a");
        ReflectionTestUtils.setField(record, "description", "bc");
        assertNotEquals(left, HeritageReviewTokens.of(record, List.of()));
    }

    @Test void decimalScaleAndLocaleDoNotCauseFalseConflicts() {
        var record = HeritageVerificationFixture.draft(HeritageVerificationTarget.HERITAGE_SITE);
        ReflectionTestUtils.setField(record, "latitude", new BigDecimal("31.100000"));
        String hash = HeritageReviewTokens.of(record, List.of(2L));
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.FRANCE);
            ReflectionTestUtils.setField(record, "latitude", new BigDecimal("31.1"));
            assertEquals(hash, HeritageReviewTokens.of(record, List.of(2L)));
        } finally { Locale.setDefault(previous); }
    }

    @Test void editorialTimestampsAreNotRevisionsAndIdenticalStateCanRepeatAToken() {
        var record = HeritageVerificationFixture.draft(HeritageVerificationTarget.VILLAGE_HISTORY);
        String initial = HeritageReviewTokens.of(record, List.of(2L));
        ReflectionTestUtils.setField(record, "updatedAt", Instant.parse("2026-11-29T00:00:00Z"));
        assertEquals(initial, HeritageReviewTokens.of(record, List.of(2L)));
        record.verifyDraft();
        assertNotEquals(initial, HeritageReviewTokens.of(record, List.of(2L)));
        record.reopenForRevision();
        assertEquals(initial, HeritageReviewTokens.of(record, List.of(2L))); // Explicit ABA limitation.
    }
}
