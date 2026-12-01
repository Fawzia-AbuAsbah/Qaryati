package com.qaryati.integration.demo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class A04VerificationDatabaseGuardTest {
    @Test
    void acceptsExactOfflineConfiguration() {
        assertDoesNotThrow(() -> validate(environment(A04VerificationDatabaseGuard.URL)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"qaryati_db", "qaryati_test_db", "qaryati_real_data", "qaryati_v3_migration_20261130",
            "qaryati_e2e_demo_20261130", "postgres", "template0", "template1"})
    void rejectsProtectedTargetsBeforeAnyConnection(String database) {
        assertThrows(IllegalStateException.class,
                () -> validate(environment("jdbc:postgresql://127.0.0.1:5432/" + database)));
    }

    @Test
    void rejectsMissingApprovalAndDatasourceRoutingOverride() {
        var environment = environment(A04VerificationDatabaseGuard.URL);
        assertThrows(IllegalStateException.class, () -> A04VerificationDatabaseGuard.validateConfiguration(environment, null));
        environment.getPropertySources().addFirst(new MapPropertySource("external",
                Map.of("spring.datasource.hikari.jdbc-url", "alternate")));
        assertThrows(IllegalStateException.class, () -> validate(environment));
    }

    @Test
    void requiresExactPostgresIdentityAndNonSuperuserOwnership() {
        assertTrue(identity("127.0.0.1", 5432, A04VerificationDatabaseGuard.USERNAME, true));
        assertFalse(identity("localhost", 5432, A04VerificationDatabaseGuard.USERNAME, true));
        assertFalse(identity("127.0.0.1", 5433, A04VerificationDatabaseGuard.USERNAME, true));
        assertFalse(identity("127.0.0.1", 5432, "postgres", true));
        assertFalse(identity("127.0.0.1", 5432, A04VerificationDatabaseGuard.USERNAME, false));
    }

    private static boolean identity(String host, int port, String username, boolean nonSuperuserOwner) {
        return A04VerificationDatabaseGuard.matchesIdentity("PostgreSQL", A04VerificationDatabaseGuard.DATABASE,
                username, host, port, nonSuperuserOwner);
    }

    private static void validate(MockEnvironment environment) {
        A04VerificationDatabaseGuard.validateConfiguration(environment, A04VerificationDatabaseGuard.APPROVAL_VALUE);
    }

    private static MockEnvironment environment(String url) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(A04VerificationDatabaseGuard.PROFILE);
        environment.getPropertySources().addFirst(new MapPropertySource(
                "Config resource 'class path resource [application-a04-verification.properties]'", Map.of(
                "spring.datasource.url", url,
                "spring.datasource.username", A04VerificationDatabaseGuard.USERNAME,
                "spring.datasource.password", "test-fixture",
                "spring.flyway.enabled", "false",
                "spring.flyway.clean-disabled", "true",
                "spring.liquibase.enabled", "false",
                "spring.sql.init.mode", "never",
                "spring.jpa.generate-ddl", "false",
                "spring.jpa.hibernate.ddl-auto", "validate",
                "spring.main.allow-bean-definition-overriding", "false")));
        return environment;
    }
}
