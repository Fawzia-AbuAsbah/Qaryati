package com.qaryati.integration.demo;

import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.jdbc.datasource.AbstractDataSource;

import javax.sql.DataSource;
import javax.sql.XADataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Exact, already-migrated target for the separately approved A04 verification. */
public final class A04VerificationDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    static final String APPROVAL_VARIABLE = "QARYATI_A04_VERIFICATION_TESTS";
    static final String APPROVAL_VALUE = "verified-disposable-a04-target";
    static final String PROFILE = "a04-verification";
    static final String DATABASE = "qaryati_a04_verify_20261201";
    static final String USERNAME = "qaryati_a04_verify_runner";
    static final String URL = "jdbc:postgresql://127.0.0.1:5432/" + DATABASE;
    private static final Map<String, String> REQUIRED = Map.of(
            "spring.datasource.url", URL,
            "spring.datasource.username", USERNAME,
            "spring.flyway.enabled", "false",
            "spring.flyway.clean-disabled", "true",
            "spring.liquibase.enabled", "false",
            "spring.sql.init.mode", "never",
            "spring.jpa.generate-ddl", "false",
            "spring.jpa.hibernate.ddl-auto", "validate",
            "spring.main.allow-bean-definition-overriding", "false");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var environment = context.getEnvironment();
        validateConfiguration(environment, System.getenv(APPROVAL_VARIABLE));
        if (context.isActive() || context.getParent() != null
                || !(context.getBeanFactory() instanceof DefaultListableBeanFactory factory)
                || factory.isAlias("dataSource") || factory.containsBean("dataSource")
                || factory.getBeanNamesForType(DataSource.class, false, false).length != 0
                || factory.getBeanNamesForType(XADataSource.class, false, false).length != 0) {
            throw rejected("existing datasource or context");
        }

        var source = new VerifiedDataSource(environment.getRequiredProperty("spring.datasource.password"));
        verifyHistory(source);
        var definition = new RootBeanDefinition(VerifiedDataSource.class);
        definition.setInstanceSupplier(() -> source);
        factory.setAllowBeanDefinitionOverriding(false);
        factory.registerBeanDefinition("dataSource", definition);
        context.addBeanFactoryPostProcessor(candidate -> {
            if (!Arrays.equals(candidate.getBeanNamesForType(DataSource.class, false, false),
                    new String[]{"dataSource"}) || candidate.getBeanDefinition("dataSource") != definition
                    || candidate.getBeanNamesForType(XADataSource.class, false, false).length != 0) {
                throw rejected("alternative datasource");
            }
        });
    }

    static void validateConfiguration(ConfigurableEnvironment environment, String approval) {
        if (!APPROVAL_VALUE.equals(approval)) throw rejected("missing approval");
        if (!Arrays.equals(environment.getActiveProfiles(), new String[]{PROFILE})) throw rejected("wrong profile");
        DemoIntegrationDatabaseGuard.rejectExternalDatabaseRouting(environment);
        try {
            if (REQUIRED.entrySet().stream().anyMatch(entry ->
                    !entry.getValue().equals(environment.getProperty(entry.getKey())))
                    || environment.getRequiredProperty("spring.datasource.password").isBlank()) {
                throw rejected("unsafe configuration");
            }
        } catch (IllegalArgumentException failure) {
            throw rejected("unresolved configuration");
        }
    }

    private static void verifyHistory(DataSource source) {
        try (Connection connection = source.getConnection()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(5);
                try (var history = statement.executeQuery("""
                        SELECT version, success FROM public.flyway_schema_history
                        WHERE version IS NOT NULL OR NOT success ORDER BY installed_rank
                        """)) {
                    var versions = new ArrayList<String>();
                    while (history.next()) {
                        if (!history.getBoolean(2)) throw rejected("failed migration");
                        versions.add(history.getString(1));
                    }
                    if (!List.of("1", "2", "3").equals(versions)) throw rejected("wrong migration history");
                }
            } finally {
                connection.rollback();
            }
        } catch (SQLException failure) {
            throw rejected("history or connection failure");
        }
    }

    static boolean matchesIdentity(String product, String database, String user, String host, int port,
                                   boolean nonSuperuserOwner) {
        return "PostgreSQL".equals(product) && DATABASE.equals(database) && USERNAME.equals(user)
                && "127.0.0.1".equals(host) && port == 5432 && nonSuperuserOwner;
    }

    private static IllegalStateException rejected(String reason) {
        return new IllegalStateException("A04 PostgreSQL verification rejected: " + reason);
    }

    static final class VerifiedDataSource extends AbstractDataSource {
        private final String password;

        VerifiedDataSource(String password) {
            this.password = password;
        }

        @Override
        public Connection getConnection() {
            var credentials = new Properties();
            credentials.setProperty("user", USERNAME);
            credentials.setProperty("password", password);
            credentials.setProperty("connectTimeout", "5");
            credentials.setProperty("socketTimeout", "10");
            Connection connection = null;
            boolean verified = false;
            try {
                connection = DriverManager.getConnection(URL, credentials);
                try (var statement = connection.createStatement()) {
                    statement.setQueryTimeout(5);
                    try (var identity = statement.executeQuery("""
                            SELECT current_database(), current_user, host(inet_server_addr()), inet_server_port(),
                                   NOT r.rolsuper AND d.datdba = r.oid
                            FROM pg_catalog.pg_database d CROSS JOIN pg_catalog.pg_roles r
                            WHERE d.datname = current_database() AND r.rolname = current_user
                            """)) {
                        if (!identity.next() || !matchesIdentity(connection.getMetaData().getDatabaseProductName(),
                                identity.getString(1), identity.getString(2), identity.getString(3),
                                identity.getInt(4), identity.getBoolean(5))) throw rejected("wrong PostgreSQL identity");
                    }
                }
                verified = true;
                return connection;
            } catch (SQLException failure) {
                throw rejected("connection or identity check failed");
            } finally {
                if (!verified && connection != null) {
                    try { connection.close(); } catch (SQLException ignored) { /* Keep diagnostics private. */ }
                }
            }
        }

        @Override
        public Connection getConnection(String username, String suppliedPassword) {
            throw rejected("per-call credentials are not allowed");
        }
    }
}
