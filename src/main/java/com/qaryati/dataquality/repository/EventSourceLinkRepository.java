package com.qaryati.dataquality.repository;

import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

/** SQL against existing tables; no dependency on Heritage's internal entity model. */
@Repository
public class EventSourceLinkRepository {
    private final EntityManager entityManager;
    public EventSourceLinkRepository(EntityManager entityManager) { this.entityManager = entityManager; }

    public boolean eventExists(Long eventId, boolean lock) {
        // All integration writes acquire the same row lock as Heritage CRUD/verification.
        // Recheck persisted status under that lock; caller-side snapshots alone are insufficient.
        List<?> rows = entityManager.createNativeQuery(lock
                ? "SELECT verification_status FROM public.historical_events WHERE id = :id FOR UPDATE"
                : "SELECT id FROM public.historical_events WHERE id = :id")
                .setParameter("id", eventId).getResultList();
        if (lock && !rows.isEmpty() && !"DRAFT".equals(rows.getFirst()))
            throw new IllegalStateException("Source associations may only be changed on DRAFT records");
        return !rows.isEmpty();
    }

    public List<Long> sourceIds(Long eventId) {
        List<?> rows = entityManager.createNativeQuery(
                "SELECT source_id FROM public.event_sources WHERE event_id = :id ORDER BY source_id")
                .setParameter("id", eventId).getResultList();
        return rows.stream().map(value -> ((Number) value).longValue()).toList();
    }

    public Map<Long, List<Long>> sourceIdsByEventIds(Collection<Long> eventIds) {
        List<?> rows = entityManager.createNativeQuery("""
                SELECT event.id, links.source_id
                FROM public.historical_events event
                LEFT JOIN public.event_sources links ON links.event_id = event.id
                WHERE event.id IN (:ids)
                ORDER BY event.id, links.source_id
                """).setParameter("ids", eventIds).getResultList();
        var result = new LinkedHashMap<Long, List<Long>>();
        for (Object value : rows) {
            Object[] row = (Object[]) value;
            var ids = result.computeIfAbsent(((Number) row[0]).longValue(), ignored -> new ArrayList<>());
            if (row[1] != null) ids.add(((Number) row[1]).longValue());
        }
        result.replaceAll((id, ids) -> List.copyOf(ids));
        return Collections.unmodifiableMap(result);
    }

    public void deleteLinks(Long eventId) {
        entityManager.createNativeQuery("DELETE FROM public.event_sources WHERE event_id = :id")
                .setParameter("id", eventId).executeUpdate();
    }

    public void insert(Long eventId, Long sourceId) {
        entityManager.createNativeQuery("INSERT INTO public.event_sources(event_id, source_id) VALUES (:event, :source)")
                .setParameter("event", eventId).setParameter("source", sourceId).executeUpdate();
    }
}
