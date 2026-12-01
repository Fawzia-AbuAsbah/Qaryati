package com.qaryati.heritage.service;

import com.qaryati.heritage.entity.*;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Versioned canonical binary serialization: fixed field order, named fields, typed values,
 * explicit null markers and length-prefixed UTF-8. No locale, timestamps or JSON configuration.
 * These content-derived preconditions are neither credentials nor persistent revisions.
 * Returning to identical content/status/source IDs can reproduce a token (ABA).
 * Shared source metadata is deliberately outside this minimum approval policy.
 */
public final class HeritageReviewTokens {
    private HeritageReviewTokens() {}

    public static String of(VerifiableHeritage record, List<Long> sourceIds) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            field(out, "format", "qaryati.heritage.review.v1");
            field(out, "entityType", type(record).name());
            field(out, "id", record.getId());
            field(out, "villageId", record.getVillageId());
            field(out, "verificationStatus", record.getVerificationStatus());
            switch (record) {
                case VillageHistory history -> field(out, "overview", history.getOverview());
                case HistoricalEvent event -> {
                    field(out, "title", event.getTitle());
                    field(out, "description", event.getDescription());
                    field(out, "eventDate", event.getEventDate());
                    field(out, "yearFrom", event.getYearFrom());
                    field(out, "yearTo", event.getYearTo());
                    field(out, "datePrecision", event.getDatePrecision());
                }
                case HeritageSite site -> {
                    field(out, "name", site.getName());
                    field(out, "siteType", site.getSiteType());
                    field(out, "description", site.getDescription());
                    field(out, "latitude", site.getLatitude());
                    field(out, "longitude", site.getLongitude());
                    field(out, "conditionNotes", site.getConditionNotes());
                }
                case CulturalHeritage heritage -> {
                    field(out, "name", heritage.getName());
                    field(out, "heritageType", heritage.getHeritageType());
                    field(out, "description", heritage.getDescription());
                }
                default -> throw new IllegalArgumentException("Unsupported Heritage record");
            }
            field(out, "sourceIds", sourceIds.stream().distinct().sorted().toList());
            out.flush();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Unable to generate Heritage review token", failure);
        }
    }

    public static HeritageVerificationTarget type(VerifiableHeritage record) {
        return switch (record) {
            case VillageHistory ignored -> HeritageVerificationTarget.VILLAGE_HISTORY;
            case HistoricalEvent ignored -> HeritageVerificationTarget.HISTORICAL_EVENT;
            case HeritageSite ignored -> HeritageVerificationTarget.HERITAGE_SITE;
            case CulturalHeritage ignored -> HeritageVerificationTarget.CULTURAL_HERITAGE;
            default -> throw new IllegalArgumentException("Unsupported Heritage record");
        };
    }

    private static void field(DataOutputStream out, String name, Object value) throws IOException {
        text(out, name);
        if (value == null) { out.writeByte(0); return; }
        switch (value) {
            case String string -> { out.writeByte(1); text(out, string); }
            case Long number -> { out.writeByte(2); out.writeLong(number); }
            case Integer number -> { out.writeByte(3); out.writeInt(number); }
            case BigDecimal decimal -> { out.writeByte(4); text(out, decimal.stripTrailingZeros().toPlainString()); }
            case java.time.LocalDate date -> { out.writeByte(5); text(out, date.toString()); }
            case Enum<?> enumeration -> { out.writeByte(6); text(out, enumeration.name()); }
            case List<?> values -> {
                out.writeByte(7);
                out.writeInt(values.size());
                for (Object item : values) field(out, "item", item);
            }
            default -> throw new IllegalArgumentException("Unsupported canonical review value");
        }
    }

    private static void text(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }
}
