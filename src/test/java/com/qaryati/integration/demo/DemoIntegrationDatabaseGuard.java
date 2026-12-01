package com.qaryati.integration.demo;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

/**
 * Test-only gate for an independently provisioned application-demo database.
 *
 * <p>This is intentionally separate from the regular {@code qaryati_test_db}
 * guards and from the fresh-only V3 migration guard. A future live test must
 * opt in explicitly and use {@code @ActiveProfiles("demo-integration")} plus
 * this initializer. The guard never provisions, migrates, cleans, or seeds a
 * database.</p>
 */
public final class DemoIntegrationDatabaseGuard
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    public static final String APPROVAL_VARIABLE = "QARYATI_DEMO_INTEGRATION_TESTS";
    static final String APPROVAL_VALUE = "verified-disposable-demo-db";
    static final String PROFILE = "demo-integration";
    static final String HOST = "127.0.0.1";
    static final int PORT = 5432;
    static final String DATABASE = "qaryati_e2e_demo_20261130";
    static final String USERNAME = "qaryati_e2e_demo_runner";
    static final String URL = "jdbc:postgresql://" + HOST + ":" + PORT + "/" + DATABASE;
    private static final List<String> REQUIRED_MIGRATIONS = List.of("1", "2", "3");

    private final String approval;

    public DemoIntegrationDatabaseGuard() {
        this(System.getenv(APPROVAL_VARIABLE));
    }

    DemoIntegrationDatabaseGuard(String approval) {
        this.approval = approval;
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        try {
            validateConfiguration(context.getEnvironment(), approval);
            verifyMigratedDedicatedDatabase(context.getEnvironment().getRequiredProperty("spring.datasource.password"));
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                    "demo-integration-safety", safetyProperties(
                            context.getEnvironment().getRequiredProperty("spring.datasource.password"))));
        } catch (GuardRejection failure) {
            throw failure;
        } catch (SQLException | RuntimeException failure) {
            throw rejected(Rejection.CONNECTION);
        }
    }

    static void validateConfiguration(ConfigurableEnvironment environment, String approval) {
        if (!APPROVAL_VALUE.equals(approval)) throw rejected(Rejection.APPROVAL);
        if (!Arrays.equals(environment.getActiveProfiles(), new String[]{PROFILE})) {
            throw rejected(Rejection.CONFIGURATION);
        }
        rejectExternalDatabaseRouting(environment);
        require(URL.equals(environment.getProperty("spring.datasource.url")), Rejection.CONFIGURATION);
        require(USERNAME.equals(environment.getProperty("spring.datasource.username")), Rejection.CONFIGURATION);
        require(nonBlank(environment.getProperty("spring.datasource.password")), Rejection.CONFIGURATION);
        require("false".equals(environment.getProperty("spring.flyway.enabled")), Rejection.CONFIGURATION);
        require("true".equals(environment.getProperty("spring.flyway.clean-disabled")), Rejection.CONFIGURATION);
        require("false".equals(environment.getProperty("spring.liquibase.enabled")), Rejection.CONFIGURATION);
        require("never".equals(environment.getProperty("spring.sql.init.mode")), Rejection.CONFIGURATION);
        require("false".equals(environment.getProperty("spring.jpa.generate-ddl")), Rejection.CONFIGURATION);
        require("validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto")), Rejection.CONFIGURATION);
        require("false".equals(environment.getProperty("spring.main.allow-bean-definition-overriding")), Rejection.CONFIGURATION);
    }

    private static void rejectExternalDatabaseRouting(ConfigurableEnvironment environment) {
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (isInfrastructureSource(source) || isPackagedApplicationSource(source)) continue;
            if (!(source instanceof EnumerablePropertySource<?> enumerable)) {
                throw rejected(Rejection.CONFIGURATION);
            }
            for (String propertyName : enumerable.getPropertyNames()) {
                if (databaseRoutingKey(normalize(propertyName))) throw rejected(Rejection.CONFIGURATION);
            }
        }
    }

    private static boolean isInfrastructureSource(PropertySource<?> source) {
        return source instanceof PropertySource.StubPropertySource
                || source.getClass().getName().equals("org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource")
                || source.getClass().getName().equals("org.springframework.boot.env.RandomValuePropertySource");
    }

    private static boolean isPackagedApplicationSource(PropertySource<?> source) {
        return source.getName().startsWith("Config resource 'class path resource [application")
                && source.getName().contains(".properties]");
    }

    private static boolean databaseRoutingKey(String key) {
        return key.startsWith("springdatasource") || key.startsWith("springflyway")
                || key.startsWith("springjpa") || key.startsWith("springsqlinit")
                || key.startsWith("springliquibase") || key.startsWith("hibernate")
                || key.startsWith("jakartapersistence") || key.startsWith("javaxpersistence")
                || key.startsWith("jdbc") || key.equals("springmainallowbeandefinitionoverriding");
    }

    private void verifyMigratedDedicatedDatabase(String password) throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", USERNAME);
        credentials.setProperty("password", password);
        credentials.setProperty("connectTimeout", "5");
        credentials.setProperty("socketTimeout", "10");
        try (Connection connection = DriverManager.getConnection(URL, credentials)) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.createStatement()) {
                    statement.setQueryTimeout(5);
                    try (var identity = statement.executeQuery("SELECT pg_catalog.current_database(), current_user, "
                            + "pg_catalog.host(pg_catalog.inet_server_addr()), pg_catalog.inet_server_port()")) {
                        if (!identity.next() || !matchesIdentity(connection.getMetaData().getDatabaseProductName(),
                                identity.getString(1), identity.getString(2), identity.getString(3), identity.getInt(4))) {
                            throw rejected(Rejection.IDENTITY);
                        }
                    }
                    try (var history = statement.executeQuery("SELECT version FROM public.flyway_schema_history "
                            + "WHERE version IS NOT NULL AND success ORDER BY installed_rank")) {
                        var versions = new java.util.ArrayList<String>();
                        while (history.next()) versions.add(history.getString(1));
                        if (!REQUIRED_MIGRATIONS.equals(versions)) throw rejected(Rejection.READINESS);
                    }
                }
            } finally {
                connection.rollback();
            }
        }
    }

    static boolean matchesIdentity(String product, String database, String username, String host, int port) {
        return "PostgreSQL".equals(product) && DATABASE.equals(database) && USERNAME.equals(username)
                && HOST.equals(host) && PORT == port;
    }

    private static java.util.Map<String, Object> safetyProperties(String password) {
        return java.util.Map.ofEntries(
                java.util.Map.entry("spring.datasource.url", URL),
                java.util.Map.entry("spring.datasource.username", USERNAME),
                java.util.Map.entry("spring.datasource.password", password),
                java.util.Map.entry("spring.datasource.driver-class-name", "org.postgresql.Driver"),
                java.util.Map.entry("spring.flyway.enabled", "false"),
                java.util.Map.entry("spring.flyway.clean-disabled", "true"),
                java.util.Map.entry("spring.liquibase.enabled", "false"),
                java.util.Map.entry("spring.sql.init.mode", "never"),
                java.util.Map.entry("spring.jpa.generate-ddl", "false"),
                java.util.Map.entry("spring.jpa.hibernate.ddl-auto", "validate"),
                java.util.Map.entry("spring.main.allow-bean-definition-overriding", "false"));
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static void require(boolean condition, Rejection category) {
        if (!condition) throw rejected(category);
    }

    private static GuardRejection rejected(Rejection category) {
        return new GuardRejection(category);
    }

    enum Rejection { APPROVAL, CONFIGURATION, CONNECTION, IDENTITY, READINESS }

    static final class GuardRejection extends IllegalStateException {
        GuardRejection(Rejection category) {
            super("Demo integration test rejected: " + category + "; details withheld");
        }
    }
}
