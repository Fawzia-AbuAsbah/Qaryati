package com.qaryati.dataquality.api;

import java.math.BigDecimal;
import java.util.Set;

/** Reviewed village identity and geographic metadata; free-text origin and location details are excluded. */
public record VillageAuditSnapshot(Long governorateId, Long localAuthorityId, String nameAr, String nameEn,
                                  BigDecimal latitude, BigDecimal longitude, BigDecimal elevationM,
                                  BigDecimal areaKm2, String status) {
    public VillageAuditSnapshot {
        if (governorateId == null || governorateId <= 0 || localAuthorityId != null && localAuthorityId <= 0
                || nameAr == null || nameAr.isBlank() || nameAr.length() > 180
                || nameEn != null && nameEn.length() > 180
                || (latitude == null) != (longitude == null)
                || !coordinate(latitude, 90) || !coordinate(longitude, 180)
                || !numeric(elevationM, 9, 2) || !numeric(areaKm2, 12, 3)
                || areaKm2 != null && areaKm2.signum() <= 0
                || !Set.of("DRAFT", "UNDER_REVIEW", "VERIFIED", "REJECTED").contains(status)) {
            throw new IllegalArgumentException("Invalid village audit snapshot");
        }
    }

    private static boolean coordinate(BigDecimal value, int bound) {
        return value == null || numeric(value, 9, 6)
                && value.abs().compareTo(BigDecimal.valueOf(bound)) <= 0;
    }

    private static boolean numeric(BigDecimal value, int precision, int scale) {
        if (value == null || value.signum() == 0) {
            return true;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        long integerDigits = (long) normalized.precision() - normalized.scale();
        return normalized.scale() <= scale && integerDigits <= precision - scale;
    }
}
