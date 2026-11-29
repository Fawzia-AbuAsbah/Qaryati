package com.qaryati.village.service;

import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.village.entity.Village;
import com.qaryati.village.entity.VillageName;
import com.qaryati.village.entity.VillageRelation;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * Versioned canonical binary serialization: fixed field order, named fields, typed values,
 * explicit null markers and length-prefixed UTF-8. No locale, JSON configuration or update
 * timestamps. Names and relations are ordered by ID, source links by source ID. The token is a
 * content-derived precondition, not a credential or a persistent revision: returning to
 * identical content can reproduce a token (ABA). Shared source metadata (title, URL, ...) is
 * deliberately outside the token; only the persisted associations and claim notes are covered.
 */
public final class VillageReviewTokens {
    private VillageReviewTokens() {}

    public static String of(Village village, List<VillageName> names, List<VillageRelation> relations,
            List<VillageSourceLink> sourceLinks) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            field(out, "format", "qaryati.village.review.v1");
            field(out, "id", village.getId());
            field(out, "governorateId", village.getGovernorate() == null ? null : village.getGovernorate().getId());
            field(out, "localAuthorityId", village.getLocalAuthority() == null ? null : village.getLocalAuthority().getId());
            field(out, "nameAr", village.getNameAr());
            field(out, "nameEn", village.getNameEn());
            field(out, "nameOrigin", village.getNameOrigin());
            field(out, "locationDescription", village.getLocationDescription());
            field(out, "latitude", village.getLatitude());
            field(out, "longitude", village.getLongitude());
            field(out, "elevationM", village.getElevationM());
            field(out, "areaKm2", village.getAreaKm2());
            field(out, "status", village.getStatus());
            field(out, "archivedAt", village.getArchivedAt());

            var orderedNames = names.stream().sorted(Comparator.comparing(VillageName::getId)).toList();
            count(out, "names", orderedNames.size());
            for (VillageName name : orderedNames) {
                field(out, "nameId", name.getId());
                field(out, "name", name.getName());
                field(out, "languageCode", name.getLanguageCode());
                field(out, "nameType", name.getNameType());
                field(out, "notes", name.getNotes());
            }

            var orderedRelations = relations.stream().sorted(Comparator.comparing(VillageRelation::getId)).toList();
            count(out, "relations", orderedRelations.size());
            for (VillageRelation relation : orderedRelations) {
                field(out, "relationId", relation.getId());
                field(out, "relatedVillageId",
                        relation.getRelatedVillage() == null ? null : relation.getRelatedVillage().getId());
                field(out, "relatedPlaceName", relation.getRelatedPlaceName());
                field(out, "relationType", relation.getRelationType());
                field(out, "distanceKm", relation.getDistanceKm());
            }

            var orderedLinks = sourceLinks.stream().sorted(Comparator.comparing(VillageSourceLink::sourceId)).toList();
            count(out, "sources", orderedLinks.size());
            for (VillageSourceLink link : orderedLinks) {
                field(out, "sourceId", link.sourceId());
                field(out, "claimNote", link.claimNote());
            }
            out.flush();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Unable to generate village review token", failure);
        }
    }

    private static void count(DataOutputStream out, String name, int size) throws IOException {
        text(out, name);
        out.writeByte(9);
        out.writeInt(size);
    }

    private static void field(DataOutputStream out, String name, Object value) throws IOException {
        text(out, name);
        if (value == null) { out.writeByte(0); return; }
        switch (value) {
            case String string -> { out.writeByte(1); text(out, string); }
            case Long number -> { out.writeByte(2); out.writeLong(number); }
            case BigDecimal decimal -> { out.writeByte(4); text(out, decimal.stripTrailingZeros().toPlainString()); }
            case Instant instant -> { out.writeByte(5); out.writeLong(instant.getEpochSecond()); out.writeInt(instant.getNano()); }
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
