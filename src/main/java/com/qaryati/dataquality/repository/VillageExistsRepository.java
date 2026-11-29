
package com.qaryati.dataquality.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class VillageExistsRepository {

    /** Persisted lifecycle state read under the village row lock. */
    public record LockedVillage(String status, boolean archived) {
        public boolean editableDraft() { return "DRAFT".equals(status) && !archived; }
    }

    private final JdbcTemplate jdbcTemplate;

    public VillageExistsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean existsById(Long villageId) {

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.villages WHERE id = ?",
                Integer.class,
                villageId
        );

        return count != null && count > 0;
    }

    /**
     * Acquires the same village row lock as Village edits and canonical verification (FOR UPDATE
     * conflicts with Hibernate's PESSIMISTIC_WRITE). Must run inside the caller's transaction;
     * JpaTransactionManager exposes that transaction's JDBC connection to JdbcTemplate.
     * Callers lock exactly one village row first, so lock ordering cannot deadlock.
     */
    public Optional<LockedVillage> lockForUpdate(Long villageId) {
        List<LockedVillage> rows = jdbcTemplate.query(
                "SELECT status, archived_at IS NOT NULL AS archived FROM public.villages WHERE id = ? FOR UPDATE",
                (row, index) -> new LockedVillage(row.getString("status"), row.getBoolean("archived")),
                villageId
        );
        return rows.stream().findFirst();
    }
}
