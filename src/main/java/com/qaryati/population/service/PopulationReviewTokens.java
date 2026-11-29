package com.qaryati.population.service;

import com.qaryati.population.entity.PopulationRecord;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * Versioned canonical binary serialization: fixed field order, named fields, typed values,
 * explicit null markers and length-prefixed UTF-8. Covers every editable field plus identity and
 * status; created/updated timestamps are excluded. A content-derived precondition, not a credential
 * or persistent revision: returning to identical content reproduces a token (ABA). Shared source
 * metadata (title, URL, ...) is outside the token; only the persisted source ID is covered.
 */
public final class PopulationReviewTokens {
    private PopulationReviewTokens() {}

    public static String of(PopulationRecord record) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            field(out, "format", "qaryati.population.review.v1");
            field(out, "id", record.getId());
            field(out, "villageId", record.getVillageId());
            field(out, "verificationStatus", record.getVerificationStatus());
            field(out, "referenceYear", record.getReferenceYear());
            field(out, "referenceDate", record.getReferenceDate());
            field(out, "populationCount", record.getPopulationCount());
            field(out, "methodology", record.getMethodology());
            field(out, "sourceId", record.getSourceId());
            field(out, "notes", record.getNotes());
            out.flush();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Unable to generate population review token", failure);
        }
    }

    private static void field(DataOutputStream out, String name, Object value) throws IOException {
        text(out, name);
        if (value == null) { out.writeByte(0); return; }
        switch (value) {
            case String string -> { out.writeByte(1); text(out, string); }
            case Long number -> { out.writeByte(2); out.writeLong(number); }
            case Integer number -> { out.writeByte(3); out.writeInt(number); }
            case LocalDate date -> { out.writeByte(5); text(out, date.toString()); }
            case Enum<?> enumeration -> { out.writeByte(6); text(out, enumeration.name()); }
            default -> throw new IllegalArgumentException("Unsupported canonical review value");
        }
    }

    private static void text(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }
}
