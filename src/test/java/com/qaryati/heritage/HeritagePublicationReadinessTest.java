package com.qaryati.heritage;

import com.qaryati.heritage.dto.VerifyHeritageRequest;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.service.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class HeritagePublicationReadinessTest {
    static ValidatorFactory validation;
    HeritageVerificationFixture f;
    @BeforeAll static void open() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void close() { validation.close(); }
    @BeforeEach void setup() { f = new HeritageVerificationFixture(validation.getValidator()); HeritageVerificationServiceTest.role("ADMIN"); }
    @AfterEach void clear() { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    @ParameterizedTest @EnumSource(DatePrecision.class)
    void acceptsActualDatePrecisionSemantics(DatePrecision precision) {
        var event = f.prepare(HeritageVerificationTarget.HISTORICAL_EVENT);
        ReflectionTestUtils.setField(event, "datePrecision", precision);
        if (precision == DatePrecision.EXACT) ReflectionTestUtils.setField(event, "eventDate", LocalDate.of(1948, 5, 1));
        if (precision == DatePrecision.YEAR || precision == DatePrecision.PERIOD) ReflectionTestUtils.setField(event, "yearFrom", 1948);
        if (precision == DatePrecision.PERIOD) ReflectionTestUtils.setField(event, "yearTo", 1950);
        f.service.verify(HeritageVerificationTarget.HISTORICAL_EVENT, 3L, new VerifyHeritageRequest(f.token()));
        assertEquals(VerificationStatus.VERIFIED, event.getVerificationStatus());
    }

    @Test void rejectsInconsistentEventDatesBeforeMutation() {
        f.prepare(HeritageVerificationTarget.HISTORICAL_EVENT);
        ReflectionTestUtils.setField(f.record, "eventDate", LocalDate.of(1948, 5, 1)); // UNKNOWN cannot carry a date.
        HeritageVerificationServiceTest.status(409, () -> f.service.verify(HeritageVerificationTarget.HISTORICAL_EVENT,
                3L, new VerifyHeritageRequest(f.token())));
        assertEquals(VerificationStatus.DRAFT, f.record.getVerificationStatus());
        org.mockito.Mockito.verifyNoInteractions(f.audits);
    }

    @Test void acceptsNullableSiteContentAndCoordinates() {
        f.prepare(HeritageVerificationTarget.HERITAGE_SITE);
        ReflectionTestUtils.setField(f.record, "conditionNotes", null);
        f.service.verify(HeritageVerificationTarget.HERITAGE_SITE, 3L, new VerifyHeritageRequest(f.token()));
        assertEquals(VerificationStatus.VERIFIED, f.record.getVerificationStatus());
    }

    @Test void rejectsInvalidCoordinatePairAndEntityLengthConstraints() {
        f.prepare(HeritageVerificationTarget.HERITAGE_SITE);
        ReflectionTestUtils.setField(f.record, "latitude", new BigDecimal("31.1"));
        HeritageVerificationServiceTest.status(409, () -> f.service.verify(HeritageVerificationTarget.HERITAGE_SITE,
                3L, new VerifyHeritageRequest(f.token())));
        ReflectionTestUtils.setField(f.record, "latitude", null);
        ReflectionTestUtils.setField(f.record, "name", "x".repeat(251));
        HeritageVerificationServiceTest.status(409, () -> f.service.verify(HeritageVerificationTarget.HERITAGE_SITE,
                3L, new VerifyHeritageRequest(f.token())));
        assertEquals(VerificationStatus.DRAFT, f.record.getVerificationStatus());
        org.mockito.Mockito.verifyNoInteractions(f.audits);
    }
}
