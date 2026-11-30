package com.qaryati.integration.demo;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

class DemoIntegrationDatabaseGuardTest {

    @Test
    void acceptsOnlyTheDedicatedDemoTargetContract() {
        assertDoesNotThrow(() -> DemoIntegrationDatabaseGuard.validateConfiguration(environment(),
                DemoIntegrationDatabaseGuard.APPROVAL_VALUE));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/qaryati_db",
            "jdbc:postgresql://127.0.0.1:5432/qaryati_test_db",
            "jdbc:postgresql://localhost:5432/qaryati_e2e_demo_20261130",
            "jdbc:postgresql://127.0.0.1:5433/qaryati_e2e_demo_20261130",
            "jdbc:postgresql://127.0.0.1:5432/other_database"})
    void rejectsWrongDatabaseHostOrPort(String url) {
        MockEnvironment environment = environment();
        environment.setProperty("spring.datasource.url", url);
        assertRejected(environment);
    }

    @Test
    void rejectsWrongDedicatedRole() {
        MockEnvironment environment = environment();
        environment.setProperty("spring.datasource.username", "postgres");
        assertRejected(environment);
    }

    @Test
    void rejectsMissingOrIncorrectApproval() {
        assertRejected(environment(), null);
        assertRejected(environment(), "verified-test-db");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spring.flyway.url", "spring.datasource.hikari.jdbc-url",
            "spring.jpa.properties.hibernate.connection.url", "spring.sql.init.mode"})
    void rejectsExternalAlternativeDatabaseRouting(String key) {
        MockEnvironment environment = environment();
        environment.getPropertySources().addFirst(new MapPropertySource("external-test-override",
                Map.of(key, "unsafe")));
        assertRejected(environment);
    }

    @Test
    void identityComparisonRejectsEveryNonDedicatedComponent() {
        assertTrue(DemoIntegrationDatabaseGuard.matchesIdentity("PostgreSQL",
                DemoIntegrationDatabaseGuard.DATABASE, DemoIntegrationDatabaseGuard.USERNAME,
                DemoIntegrationDatabaseGuard.HOST, DemoIntegrationDatabaseGuard.PORT));
        assertFalse(DemoIntegrationDatabaseGuard.matchesIdentity("PostgreSQL", "qaryati_test_db",
                DemoIntegrationDatabaseGuard.USERNAME, DemoIntegrationDatabaseGuard.HOST,
                DemoIntegrationDatabaseGuard.PORT));
        assertFalse(DemoIntegrationDatabaseGuard.matchesIdentity("PostgreSQL",
                DemoIntegrationDatabaseGuard.DATABASE, "postgres", DemoIntegrationDatabaseGuard.HOST,
                DemoIntegrationDatabaseGuard.PORT));
        assertFalse(DemoIntegrationDatabaseGuard.matchesIdentity("PostgreSQL",
                DemoIntegrationDatabaseGuard.DATABASE, DemoIntegrationDatabaseGuard.USERNAME, "localhost",
                DemoIntegrationDatabaseGuard.PORT));
        assertFalse(DemoIntegrationDatabaseGuard.matchesIdentity("PostgreSQL",
                DemoIntegrationDatabaseGuard.DATABASE, DemoIntegrationDatabaseGuard.USERNAME,
                DemoIntegrationDatabaseGuard.HOST, 5433));
    }

    private static MockEnvironment environment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(DemoIntegrationDatabaseGuard.PROFILE);
        environment.getPropertySources().addFirst(new MapPropertySource(
                "Config resource 'class path resource [application-demo-integration.properties]'", Map.of(
                        "spring.datasource.url", DemoIntegrationDatabaseGuard.URL,
                        "spring.datasource.username", DemoIntegrationDatabaseGuard.USERNAME,
                        "spring.datasource.password", "fixture-password",
                        "spring.flyway.enabled", "false",
                        "spring.flyway.clean-disabled", "true",
                        "spring.liquibase.enabled", "false",
                        "spring.sql.init.mode", "never",
                        "spring.jpa.generate-ddl", "false",
                        "spring.jpa.hibernate.ddl-auto", "validate",
                        "spring.main.allow-bean-definition-overriding", "false")));
        return environment;
    }

    private static void assertRejected(MockEnvironment environment) {
        assertRejected(environment, DemoIntegrationDatabaseGuard.APPROVAL_VALUE);
    }

    private static void assertRejected(MockEnvironment environment, String approval) {
        DemoIntegrationDatabaseGuard.GuardRejection error = assertThrows(
                DemoIntegrationDatabaseGuard.GuardRejection.class,
                () -> DemoIntegrationDatabaseGuard.validateConfiguration(environment, approval));
        assertFalse(error.getMessage().contains("fixture-password"));
        assertFalse(error.getMessage().contains("qaryati_test_db"));
    }
}
