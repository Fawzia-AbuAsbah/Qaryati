package com.qaryati.village.service;

import com.qaryati.dataquality.api.VillageSourceLink;
import com.qaryati.village.entity.Governorate;
import com.qaryati.village.entity.LocalAuthority;
import com.qaryati.village.entity.Village;
import com.qaryati.village.entity.VillageName;
import com.qaryati.village.entity.VillageNameType;
import com.qaryati.village.entity.VillageRelation;
import com.qaryati.village.entity.VillageRelationType;
import com.qaryati.village.entity.VillageStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class VillageReviewTokensTest {

    static Village village() {
        var governorate = new Governorate();
        governorate.setId(3L);
        var value = new Village();
        value.setId(7L);
        value.setGovernorate(governorate);
        value.setNameAr("دير غسانة");
        value.setNameEn("Deir Ghassana");
        value.setNameOrigin("origin");
        value.setLocationDescription("description");
        value.setLatitude(new BigDecimal("32.035000"));
        value.setLongitude(new BigDecimal("35.105000"));
        value.setElevationM(new BigDecimal("610.00"));
        value.setAreaKm2(new BigDecimal("4.500"));
        value.setStatus(VillageStatus.DRAFT);
        value.setUpdatedAt(Instant.parse("2026-11-01T00:00:00Z"));
        return value;
    }

    static VillageName name(Long id, String text) {
        var value = new VillageName();
        value.setId(id); value.setName(text); value.setLanguageCode("ar"); value.setNameType(VillageNameType.ALTERNATIVE);
        return value;
    }

    static VillageRelation relation(Long id, Village related) {
        var value = new VillageRelation();
        value.setId(id); value.setRelatedVillage(related); value.setRelationType(VillageRelationType.ADJACENT);
        return value;
    }

    static String token(Village village, List<VillageName> names, List<VillageRelation> relations,
            List<VillageSourceLink> links) {
        return VillageReviewTokens.of(village, names, relations, links);
    }

    @Test
    void tokenIsDeterministicLowercaseSha256AndIndependentOfInputOrder() {
        var village = village();
        var a = name(1L, "a"); var b = name(2L, "b");
        var related = village(); related.setId(9L);
        var r1 = relation(5L, related); var r2 = relation(6L, null);
        r2.setRelatedPlaceName("place");
        var l1 = new VillageSourceLink(2L, "x"); var l2 = new VillageSourceLink(4L, null);
        String first = token(village, List.of(a, b), List.of(r1, r2), List.of(l1, l2));
        assertTrue(first.matches("[0-9a-f]{64}"));
        assertEquals(first, token(village, List.of(b, a), List.of(r2, r1), List.of(l2, l1)));
        assertEquals(first, token(village, List.of(a, b), List.of(r1, r2), List.of(l1, l2)));
    }

    @Test
    void updateTimestampAndEquivalentDecimalScaleDoNotChangeTheToken() {
        var village = village();
        String before = token(village, List.of(), List.of(), List.of());
        village.setUpdatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        village.setElevationM(new BigDecimal("610"));
        assertEquals(before, token(village, List.of(), List.of(), List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"governorate", "localAuthority", "nameAr", "nameEn", "nameOrigin", "locationDescription",
            "latitude", "longitude", "elevation", "area", "status", "archived"})
    void everyCoveredVillageFieldChangesTheToken(String field) {
        var village = village();
        String before = token(village, List.of(), List.of(), List.of());
        Consumer<Village> change = switch (field) {
            case "governorate" -> v -> { var g = new Governorate(); g.setId(4L); v.setGovernorate(g); };
            case "localAuthority" -> v -> { var a = new LocalAuthority(); ReflectionTestUtils.setField(a, "id", 2L); v.setLocalAuthority(a); };
            case "nameAr" -> v -> v.setNameAr("دير غسانه");
            case "nameEn" -> v -> v.setNameEn(null);
            case "nameOrigin" -> v -> v.setNameOrigin("origin ");
            case "locationDescription" -> v -> v.setLocationDescription("other");
            case "latitude" -> v -> v.setLatitude(new BigDecimal("32.035001"));
            case "longitude" -> v -> v.setLongitude(new BigDecimal("35.105001"));
            case "elevation" -> v -> v.setElevationM(null);
            case "area" -> v -> v.setAreaKm2(new BigDecimal("4.501"));
            case "status" -> v -> v.setStatus(VillageStatus.VERIFIED);
            default -> v -> v.setArchivedAt(Instant.parse("2026-11-02T00:00:00Z"));
        };
        change.accept(village);
        assertNotEquals(before, token(village, List.of(), List.of(), List.of()));
    }

    @Test
    void namesRelationsSourcesAndClaimNotesAreCovered() {
        var village = village();
        var name = name(1L, "a");
        var relation = relation(5L, null);
        relation.setRelatedPlaceName("place");
        var link = new VillageSourceLink(2L, "note");
        String base = token(village, List.of(name), List.of(relation), List.of(link));
        assertNotEquals(base, token(village, List.of(), List.of(relation), List.of(link)));
        assertNotEquals(base, token(village, List.of(name), List.of(), List.of(link)));
        assertNotEquals(base, token(village, List.of(name), List.of(relation), List.of()));
        assertNotEquals(base, token(village, List.of(name), List.of(relation), List.of(new VillageSourceLink(2L, null))));
        assertNotEquals(base, token(village, List.of(name), List.of(relation), List.of(link, new VillageSourceLink(3L, null))));
        name.setNotes("note");
        assertNotEquals(base, token(village, List.of(name), List.of(relation), List.of(link)));
        name.setNotes(null);
        relation.setDistanceKm(BigDecimal.ONE);
        assertNotEquals(base, token(village, List.of(name), List.of(relation), List.of(link)));
    }

    @Test
    void nullAndEmptyTextAreDistinct() {
        var village = village();
        village.setNameOrigin(null);
        String nullOrigin = token(village, List.of(), List.of(), List.of());
        village.setNameOrigin("");
        assertNotEquals(nullOrigin, token(village, List.of(), List.of(), List.of()));
    }
}
