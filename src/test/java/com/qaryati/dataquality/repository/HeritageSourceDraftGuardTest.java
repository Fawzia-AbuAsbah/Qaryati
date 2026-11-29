package com.qaryati.dataquality.repository;

import com.qaryati.dataquality.api.SourceLookup;
import com.qaryati.dataquality.service.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** SQL shape and service/repository wiring with EntityManager doubles, not PostgreSQL concurrency proof. */
class HeritageSourceDraftGuardTest {
    static Stream<String> tables() { return Stream.of("village_histories", "historical_events", "heritage_sites", "cultural_heritage"); }

    Consumer<List<Long>> replace(String table, EntityManager em, SourceLookup sources) {
        return switch (table) {
            case "village_histories" -> ids -> new VillageHistorySourceLinksService(new VillageHistorySourceLinkRepository(em), sources).replaceSources(3L, ids);
            case "historical_events" -> ids -> new EventSourceLinksService(new EventSourceLinkRepository(em), sources).replaceSources(3L, ids);
            case "heritage_sites" -> ids -> new HeritageSiteSourceLinksService(new HeritageSiteSourceLinkRepository(em), sources).replaceSources(3L, ids);
            case "cultural_heritage" -> ids -> new CulturalHeritageSourceLinksService(new CulturalHeritageSourceLinkRepository(em), sources).replaceSources(3L, ids);
            default -> throw new IllegalArgumentException();
        };
    }

    Consumer<List<Long>> initial(String table, EntityManager em, SourceLookup sources) {
        return switch (table) {
            case "village_histories" -> ids -> new VillageHistorySourceLinksService(new VillageHistorySourceLinkRepository(em), sources).linkNewHistory(3L, ids);
            case "historical_events" -> ids -> new EventSourceLinksService(new EventSourceLinkRepository(em), sources).linkNewEvent(3L, ids);
            case "heritage_sites" -> ids -> new HeritageSiteSourceLinksService(new HeritageSiteSourceLinkRepository(em), sources).linkNewSite(3L, ids);
            case "cultural_heritage" -> ids -> new CulturalHeritageSourceLinksService(new CulturalHeritageSourceLinkRepository(em), sources).linkNewCulturalHeritage(3L, ids);
            default -> throw new IllegalArgumentException();
        };
    }

    @ParameterizedTest @MethodSource("tables")
    void integrationWritesRejectAllNonDraftStatusesBeforeSourcesOrSqlMutation(String table) {
        for (String status : List.of("VERIFIED", "UNDER_REVIEW", "REJECTED", "DISPUTED")) {
            var em = mock(EntityManager.class);
            var query = mock(Query.class);
            var sources = mock(SourceLookup.class);
            when(em.createNativeQuery(anyString())).thenReturn(query);
            when(query.setParameter("id", 3L)).thenReturn(query);
            when(query.getResultList()).thenReturn(List.of(status));
            assertThrows(IllegalStateException.class, () -> replace(table, em, sources).accept(List.of(2L)));
            assertThrows(IllegalStateException.class, () -> initial(table, em, sources).accept(List.of(2L)));
            verify(em, times(2)).createNativeQuery("SELECT verification_status FROM public." + table + " WHERE id = :id FOR UPDATE");
            verify(query, never()).executeUpdate();
            verifyNoInteractions(sources);
            verifyNoMoreInteractions(em);
        }
    }

    @ParameterizedTest @MethodSource("tables")
    void draftWriteRetainsParentLockBeforeSourceValidationAndMutation(String table) {
        var em = mock(EntityManager.class);
        var query = mock(Query.class);
        var sources = mock(SourceLookup.class);
        when(em.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of("DRAFT"));
        replace(table, em, sources).accept(List.of(2L));
        var order = inOrder(em, query, sources);
        order.verify(em).createNativeQuery("SELECT verification_status FROM public." + table + " WHERE id = :id FOR UPDATE");
        order.verify(query).setParameter("id", 3L);
        order.verify(query).getResultList();
        order.verify(sources).requireExists(2L);
        verify(query, times(2)).executeUpdate();
    }
}
