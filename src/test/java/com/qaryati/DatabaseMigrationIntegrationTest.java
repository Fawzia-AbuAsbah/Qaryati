package com.qaryati;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import javax.sql.DataSource;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = MigrationTestDatabaseGuard.class)
class DatabaseMigrationIntegrationTest {
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    @Test
    void migrationsApplyInOrderThroughV3AndSourceRelationshipsKeepRealForeignKeys() {
        assertTrue(flyway.validateWithResult().validationSuccessful);
        assertEquals(List.of("1", "2", "3"), jdbc.queryForList(
                "select version from public.flyway_schema_history where version is not null and success order by installed_rank",
                String.class));
        assertEquals(27, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema='public' and table_type='BASE TABLE' and table_name <> 'flyway_schema_history'
                """, Integer.class));
        var sourceReferences = jdbc.queryForList("""
                select c.relname from pg_constraint k
                join pg_class c on c.oid=k.conrelid
                where k.contype='f' and k.convalidated and k.confrelid='public.sources'::regclass
                """, String.class);
        assertEquals(Set.of("population_records", "village_sources", "history_sources", "event_sources",
                "heritage_site_sources", "cultural_heritage_sources"), Set.copyOf(sourceReferences));
    }

    @Test
    void v3OriginColumnAllowsLegacyNullAndKnownOrigins() throws SQLException {
        var column = jdbc.queryForMap("""
                select data_type, character_maximum_length, is_nullable, column_default
                from information_schema.columns
                where table_schema = 'public' and table_name = 'verification_records' and column_name = 'origin'
                """);
        assertEquals("character varying", column.get("data_type"));
        assertEquals(16, ((Number) column.get("character_maximum_length")).intValue());
        assertEquals("YES", column.get("is_nullable"));
        assertNull(column.get("column_default"));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from pg_constraint
                where conrelid = 'public.verification_records'::regclass
                  and conname = 'ck_verification_origin' and contype = 'c' and convalidated
                """, Integer.class));

        inRolledBackTransaction(connection -> {
            long reviewerId = insertReviewer(connection);
            long legacyId = insertVerification(connection, reviewerId, null);
            long manualId = insertVerification(connection, reviewerId, "MANUAL");
            long canonicalId = insertVerification(connection, reviewerId, "CANONICAL");

            assertNull(readOrigin(connection, legacyId));
            assertEquals("MANUAL", readOrigin(connection, manualId));
            assertEquals("CANONICAL", readOrigin(connection, canonicalId));
        });
    }

    @Test
    void v3OriginConstraintRejectsUnknownValues() throws SQLException {
        inRolledBackTransaction(connection -> {
            long reviewerId = insertReviewer(connection);
            SQLException error = assertThrows(SQLException.class,
                    () -> insertVerification(connection, reviewerId, "HISTORICAL"));
            assertEquals("23514", error.getSQLState());
        });
    }

    private void inRolledBackTransaction(SqlWork work) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                work.run(connection);
            } finally {
                connection.rollback();
            }
        }
    }

    private long insertReviewer(Connection connection) throws SQLException {
        String suffix = UUID.randomUUID().toString();
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into public.users (username, email, password_hash, display_name)
                values (?, ?, 'migration-test-only', 'Migration Test Reviewer') returning id
                """)) {
            statement.setString(1, "migration_origin_" + suffix);
            statement.setString(2, suffix + "@example.invalid");
            try (ResultSet results = statement.executeQuery()) {
                assertTrue(results.next());
                return results.getLong(1);
            }
        }
    }

    private long insertVerification(Connection connection, long reviewerId, String origin) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into public.verification_records (entity_type, entity_id, reviewer_user_id, decision, reason, origin)
                values ('VILLAGE', 1, ?, 'VERIFIED', null, ?) returning id
                """)) {
            statement.setLong(1, reviewerId);
            if (origin == null) statement.setNull(2, Types.VARCHAR); else statement.setString(2, origin);
            try (ResultSet results = statement.executeQuery()) {
                assertTrue(results.next());
                return results.getLong(1);
            }
        }
    }

    private String readOrigin(Connection connection, long recordId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select origin from public.verification_records where id = ?")) {
            statement.setLong(1, recordId);
            try (ResultSet results = statement.executeQuery()) {
                assertTrue(results.next());
                return results.getString(1);
            }
        }
    }

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection connection) throws SQLException;
    }
}
