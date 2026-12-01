package com.qaryati.integration.demo;

import com.qaryati.dataquality.api.EventSourceLinks;
import com.qaryati.integration.client.GeoapifyHttpTransport;
import com.qaryati.village.dto.GovernorateRequest;
import com.qaryati.village.dto.LocalAuthorityRequest;
import com.qaryati.village.dto.VillageNameRequest;
import com.qaryati.village.dto.VillageRelationRequest;
import com.qaryati.village.entity.LocalAuthorityType;
import com.qaryati.village.entity.VillageNameType;
import com.qaryati.village.entity.VillageRelationType;
import com.qaryati.village.service.GovernorateService;
import com.qaryati.village.service.LocalAuthorityService;
import com.qaryati.village.service.VillageNameService;
import com.qaryati.village.service.VillageRelationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("demo-integration")
@ContextConfiguration(initializers = DemoIntegrationDatabaseGuard.class)
class AdministrativeAuditAndEventLinksIntegrationTest {

    enum Resource { GOVERNORATE, LOCAL_AUTHORITY, VILLAGE_NAME, VILLAGE_RELATION }

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired GovernorateService governorates;
    @Autowired LocalAuthorityService authorities;
    @Autowired VillageNameService names;
    @Autowired VillageRelationService relations;
    @Autowired EventSourceLinks links;
    @MockitoBean GeoapifyHttpTransport transport;

    @ParameterizedTest
    @EnumSource(Resource.class)
    void missingAuditActorRollsBackFlushedCreate(Resource resource) {
        String marker = "SYNTHETIC_B03_" + UUID.randomUUID();
        var previousContext = SecurityContextHolder.getContext();
        SecurityContextHolder.clearContext();
        try {
            var transaction = new TransactionTemplate(transactions);
            assertThrows(UnexpectedRollbackException.class, () -> transaction.executeWithoutResult(status -> {
                Long governorate = insertGovernorate(marker + "_parent");
                Long village = insertVillage(governorate, marker + "_village");
                var failure = assertThrows(IllegalStateException.class,
                        () -> create(resource, governorate, village, marker));
                assertEquals("Authenticated user required for audit", failure.getMessage());
                assertTrue(status.isRollbackOnly());
                assertEquals(1L, count(resource, marker), "The service flushed the write before auditing");
            }));
            assertEquals(0L, count(resource, marker), "The rolled-back write must be absent in a new DB operation");
        } finally {
            SecurityContextHolder.setContext(previousContext);
        }
    }

    @Test
    void batchedLinksReturnOrderedIdsAndIncludeAnEventWithoutSources() {
        String marker = "SYNTHETIC_B03_" + UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            status.setRollbackOnly();
            Long governorate = insertGovernorate(marker);
            Long village = insertVillage(governorate, marker);
            Long withSources = insertEvent(village, marker);
            Long withoutSources = insertEvent(village, marker);
            Long first = insertSource(marker);
            Long second = insertSource(marker);
            jdbc.update("INSERT INTO public.event_sources(event_id, source_id) VALUES (?, ?), (?, ?)",
                    withSources, second, withSources, first);

            assertEquals(Map.of(withSources, List.of(first, second), withoutSources, List.of()),
                    links.sourceIdsByEventIds(List.of(withoutSources, withSources)));
            assertEquals(Map.of(), links.sourceIdsByEventIds(List.of()));
        });
    }

    private void create(Resource resource, Long governorate, Long village, String marker) {
        switch (resource) {
            case GOVERNORATE -> governorates.create(new GovernorateRequest(marker, null, null));
            case LOCAL_AUTHORITY -> authorities.create(new LocalAuthorityRequest(
                    governorate, marker, null, LocalAuthorityType.OTHER));
            case VILLAGE_NAME -> names.create(village, new VillageNameRequest(marker, "ar", VillageNameType.ALTERNATIVE, null));
            case VILLAGE_RELATION -> relations.create(village,
                    new VillageRelationRequest(null, marker, VillageRelationType.NEARBY, null));
        }
    }

    private long count(Resource resource, String marker) {
        String sql = switch (resource) {
            case GOVERNORATE -> "SELECT count(*) FROM public.governorates WHERE name_ar = ?";
            case LOCAL_AUTHORITY -> "SELECT count(*) FROM public.local_authorities WHERE name_ar = ?";
            case VILLAGE_NAME -> "SELECT count(*) FROM public.village_names WHERE name = ?";
            case VILLAGE_RELATION -> "SELECT count(*) FROM public.village_relations WHERE related_place_name = ?";
        };
        return jdbc.queryForObject(sql, Long.class, marker);
    }

    private Long insertGovernorate(String name) {
        return jdbc.queryForObject("INSERT INTO public.governorates(name_ar) VALUES (?) RETURNING id",
                Long.class, name);
    }

    private Long insertVillage(Long governorate, String name) {
        return jdbc.queryForObject("""
                INSERT INTO public.villages(governorate_id, name_ar, location_description)
                VALUES (?, ?, 'Synthetic rollback fixture') RETURNING id
                """, Long.class, governorate, name);
    }

    private Long insertEvent(Long village, String title) {
        return jdbc.queryForObject("""
                INSERT INTO public.historical_events(village_id, title, description, date_precision)
                VALUES (?, ?, 'Synthetic event fixture', 'UNKNOWN') RETURNING id
                """, Long.class, village, title);
    }

    private Long insertSource(String title) {
        return jdbc.queryForObject("INSERT INTO public.sources(title, source_type) VALUES (?, 'OTHER') RETURNING id",
                Long.class, title);
    }
}
