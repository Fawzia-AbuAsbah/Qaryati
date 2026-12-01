package com.qaryati;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.AbstractDataSource;

import javax.sql.DataSource;
import javax.sql.XADataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Migration-only gate. Approval must follow independent provisioning of an empty,
 * exclusively reserved disposable database on a trusted PostgreSQL server.
 * Catalog checks cannot prove exclusive ownership or prevent concurrent access.
 */
public final class MigrationTestDatabaseGuard
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    enum RejectionCategory {
        APPROVAL, CONFIGURATION, CONNECTION, IDENTITY, FRESHNESS
    }

    public static final String APPROVAL_VARIABLE = "QARYATI_MIGRATION_TESTS";
    static final String HOST = "127.0.0.1";
    static final int PORT = 5432;
    static final String DATABASE = "qaryati_v3_migration_20261130";
    static final String USERNAME = "qaryati_v3_migrator";
    static final String URL = "jdbc:postgresql://" + HOST + ":" + PORT + "/" + DATABASE;
    static final String SAFETY_SOURCE = "migration-test-safety";
    static final String IDENTITY_SQL = "SELECT pg_catalog.current_database(), current_user, "
            + "pg_catalog.host(pg_catalog.inet_server_addr()), pg_catalog.inet_server_port()";
    // Inspect metadata/existence only; never read subscription or user-mapping options.
    static final String FRESHNESS_SQL = """
            WITH target_public AS (
                SELECT oid FROM pg_catalog.pg_namespace WHERE nspname = 'public'
            )
            SELECT
                EXISTS (SELECT 1 FROM target_public),
                EXISTS (SELECT 1 FROM pg_catalog.pg_class
                        WHERE relnamespace IN (SELECT oid FROM target_public)
                          AND relname = 'flyway_schema_history'),
                (EXISTS (SELECT 1 FROM pg_catalog.pg_namespace
                         WHERE nspname NOT IN ('public', 'pg_catalog', 'information_schema', 'pg_toast'))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_class
                            WHERE relnamespace IN (SELECT oid FROM target_public))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_proc
                            WHERE pronamespace IN (SELECT oid FROM target_public))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_type
                            WHERE typnamespace IN (SELECT oid FROM target_public))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_depend
                            WHERE refclassid = 'pg_catalog.pg_namespace'::pg_catalog.regclass
                              AND refobjid IN (SELECT oid FROM target_public))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_extension WHERE extname <> 'plpgsql')
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_event_trigger)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_foreign_data_wrapper)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_foreign_server)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_user_mappings)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_publication)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_subscription
                            WHERE subdbid = (SELECT oid FROM pg_catalog.pg_database
                                             WHERE datname = pg_catalog.current_database()))
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_default_acl)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_largeobject_metadata)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_transform)
                 OR EXISTS (SELECT 1 FROM pg_catalog.pg_language
                            WHERE lanname NOT IN ('internal', 'c', 'sql', 'plpgsql')))
            """;

    private final boolean approved;

    public MigrationTestDatabaseGuard() {
        this(System.getenv(APPROVAL_VARIABLE));
    }

    // Offline regressions never consult or change the process's real approval.
    MigrationTestDatabaseGuard(String approval) {
        approved = "verified-disposable-empty-test-db".equals(approval);
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        try {
            if (context.isActive() || context.getParent() != null) throw rejected(RejectionCategory.CONFIGURATION);
            var environment = context.getEnvironment();
            validateInitialEnvironment(environment);
            if (!(context.getBeanFactory() instanceof DefaultListableBeanFactory factory)) {
                throw rejected(RejectionCategory.CONFIGURATION);
            }
            if (factory.getParentBeanFactory() != null || factory.isConfigurationFrozen()
                    || factory.isAlias("dataSource") || factory.containsBeanDefinition("dataSource")
                    || factory.containsSingleton("dataSource")
                    || factory.getBeanNamesForType(DataSource.class, false, false).length != 0
                    || factory.getBeanNamesForType(XADataSource.class, false, false).length != 0) {
                throw rejected(RejectionCategory.CONFIGURATION);
            }

            String password = environment.getRequiredProperty("spring.datasource.password");
            if (password.isBlank()) throw rejected(RejectionCategory.CONFIGURATION);
            var source = new MigrationDataSource(password);
            verifyFreshness(source);

            // A typed definition makes Boot back off; its supplier returns the exact
            // datasource used above, with identity checks on every later connection.
            var definition = new RootBeanDefinition(MigrationDataSource.class);
            definition.setInstanceSupplier(() -> source);
            definition.setPrimary(true);
            factory.setAllowBeanDefinitionOverriding(false);
            factory.registerBeanDefinition("dataSource", definition);
            context.addBeanFactoryPostProcessor(candidate -> {
                var names = candidate.getBeanNamesForType(DataSource.class, false, false);
                if (candidate != factory || candidate.getBeanDefinition("dataSource") != definition
                        || names.length != 1 || !names[0].equals("dataSource")
                        || candidate.getBeanNamesForType(XADataSource.class, false, false).length != 0) {
                    throw rejected(RejectionCategory.CONFIGURATION);
                }
                candidate.addBeanPostProcessor(new SameDataSourceEnforcer(source));
            });
            environment.getPropertySources().addFirst(new MapPropertySource(SAFETY_SOURCE, migrationProperties(password)));
        } catch (GuardRejection failure) {
            throw failure;
        } catch (SQLException failure) {
            // Property conversion and driver errors can contain credentials or URLs.
            throw rejected(RejectionCategory.CONNECTION);
        } catch (RuntimeException failure) {
            throw rejected(RejectionCategory.CONFIGURATION);
        }
    }

    private void validateInitialEnvironment(ConfigurableEnvironment environment) {
        if (!approved) throw rejected(RejectionCategory.APPROVAL);
        if (!Arrays.equals(environment.getActiveProfiles(), new String[]{"test"})) {
            throw rejected(RejectionCategory.CONFIGURATION);
        }
        for (var source : environment.getPropertySources()) {
            if (source.getClass().getName().equals(
                    "org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource")
                    || source instanceof org.springframework.core.env.PropertySource.StubPropertySource
                    || source.getClass().getName().equals("org.springframework.boot.env.RandomValuePropertySource")) continue;
            if (!(source instanceof EnumerablePropertySource<?> enumerable)) throw rejected(RejectionCategory.CONFIGURATION);
            boolean packaged = source.getName().startsWith("Config resource 'class path resource [application")
                    && (source.getName().contains("[application.properties]")
                    || source.getName().contains("[application-test.properties]"));
            for (String name : enumerable.getPropertyNames()) {
                String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                String value = environment.resolveRequiredPlaceholders(String.valueOf(source.getProperty(name)));
                if (key.equals("springprofilesactive")
                        && !"test".equals(value)) throw rejected(RejectionCategory.CONFIGURATION);
                if (key.startsWith("springconfig") || key.equals("springapplicationjson")
                        || key.equals("springprofilesinclude") || key.startsWith("springprofilesgroup")
                        || key.startsWith("springr2dbc") || key.startsWith("springjta")
                        || key.equals("springmainsources") || key.equals("springmainlazyinitialization")
                        || key.equals("springmainwebapplicationtype") || key.equals("springautoconfigureexclude")
                        || key.equals("contextinitializerclasses") || key.equals("contextlistenerclasses")) {
                    throw rejected(RejectionCategory.CONFIGURATION);
                }
                if (databaseRoutingOrDdlKey(key)
                        && (!packaged || !allowedPackagedDefault(key, value))) {
                    throw rejected(RejectionCategory.CONFIGURATION);
                }
            }
        }
    }

    private static boolean databaseRoutingOrDdlKey(String key) {
        return key.startsWith("springdatasource") || key.startsWith("springflyway")
                || key.startsWith("springjpa") || key.startsWith("springsqlinit")
                || key.startsWith("springliquibase") || key.startsWith("hibernate")
                || key.startsWith("jakartapersistence") || key.startsWith("javaxpersistence")
                || key.startsWith("jdbc") || key.equals("springmainallowbeandefinitionoverriding");
    }

    private static boolean allowedPackagedDefault(String key, String value) {
        return switch (key) {
            // These are ordinary application/test defaults. They are never used by this initializer:
            // the fixed migration-only datasource below replaces them before context refresh.
            case "springdatasourceurl" -> value.equals("jdbc:postgresql://localhost:5432/qaryati_db")
                    || value.equals("jdbc:postgresql://localhost:5432/qaryati_test_db");
            case "springdatasourceusername" -> value.equals("postgres");
            case "springdatasourcepassword" -> !value.isBlank();
            case "springjpahibernateddlauto" -> Set.of("none", "validate").contains(value);
            case "springjpashowsql", "springjpaopeninview" -> Set.of("true", "false").contains(value);
            case "springflywayenabled" -> value.equals("true");
            case "springflywaycleandisabled" -> value.equals("true");
            default -> false;
        };
    }

    private static void verifyFreshness(MigrationDataSource source) throws SQLException {
        try {
            try (Connection connection = source.openReadOnlyConnection()) {
                try {
                    try (var statement = connection.createStatement()) {
                        statement.setQueryTimeout(5);
                        try (var result = statement.executeQuery(FRESHNESS_SQL)) {
                            if (!result.next() || !result.getBoolean(1)
                                    || result.getBoolean(2) || result.getBoolean(3)) {
                                throw rejected(RejectionCategory.FRESHNESS);
                            }
                        }
                    }
                } finally {
                    connection.rollback();
                }
            }
        } catch (GuardRejection failure) {
            throw failure;
        } catch (SQLException | RuntimeException failure) {
            throw rejected(RejectionCategory.FRESHNESS);
        }
    }

    private static Map<String, Object> migrationProperties(String password) {
        var properties = new HashMap<String, Object>();
        properties.put("spring.datasource.url", URL);
        properties.put("spring.datasource.username", USERNAME);
        properties.put("spring.datasource.password", password);
        properties.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
        properties.put("spring.flyway.enabled", "true");
        properties.put("spring.flyway.clean-disabled", "true");
        properties.put("spring.flyway.baseline-on-migrate", "false");
        properties.put("spring.flyway.create-schemas", "false");
        properties.put("spring.flyway.locations", "classpath:db/migration");
        properties.put("spring.flyway.schemas", "public");
        properties.put("spring.flyway.default-schema", "public");
        properties.put("spring.flyway.table", "flyway_schema_history");
        properties.put("spring.flyway.target", "3");
        properties.put("spring.flyway.out-of-order", "false");
        properties.put("spring.flyway.validate-on-migrate", "true");
        properties.put("spring.liquibase.enabled", "false");
        properties.put("spring.sql.init.mode", "never");
        properties.put("spring.jpa.generate-ddl", "false");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.jpa.properties.hibernate.hbm2ddl.auto", "validate");
        properties.put("spring.jpa.properties.jakarta.persistence.schema-generation.database.action", "validate");
        properties.put("spring.jpa.properties.jakarta.persistence.schema-generation.scripts.action", "none");
        properties.put("spring.main.allow-bean-definition-overriding", "false");
        return properties;
    }

    private static GuardRejection rejected(RejectionCategory category) {
        return new GuardRejection(category);
    }

    static final class GuardRejection extends IllegalStateException {
        GuardRejection(RejectionCategory category) {
            super("Migration test rejected: " + category + "; details withheld");
        }
    }

    static final class SameDataSourceEnforcer implements BeanPostProcessor {
        private final DataSource expected;

        SameDataSourceEnforcer(DataSource expected) {
            this.expected = expected;
        }

        @Override
        public Object postProcessBeforeInitialization(Object bean, String name) {
            if ((bean instanceof DataSource && bean != expected) || bean instanceof XADataSource) {
                throw rejected(RejectionCategory.CONFIGURATION);
            }
            if (bean instanceof Flyway flyway && (flyway.getConfiguration() == null
                    || flyway.getConfiguration().getDataSource() != expected)) {
                throw rejected(RejectionCategory.CONFIGURATION);
            }
            return bean;
        }
    }

    static final class MigrationDataSource extends AbstractDataSource {
        private final Properties credentials = new Properties();

        MigrationDataSource(String password) {
            credentials.setProperty("user", USERNAME);
            credentials.setProperty("password", password);
            credentials.setProperty("connectTimeout", "5");
            credentials.setProperty("socketTimeout", "10");
        }

        @Override
        public Connection getConnection() throws SQLException {
            return open(false);
        }

        Connection openReadOnlyConnection() throws SQLException {
            return open(true);
        }

        private Connection open(boolean readOnly) throws SQLException {
            Connection connection = null;
            boolean transactionStarted = false;
            try {
                var requestedCredentials = new Properties();
                requestedCredentials.putAll(credentials);
                connection = DriverManager.getConnection(URL, requestedCredentials);
                if (readOnly) {
                    connection.setReadOnly(true);
                    connection.setAutoCommit(false);
                    transactionStarted = true;
                }
                if (!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) {
                    throw rejected(RejectionCategory.IDENTITY);
                }
                try (var statement = connection.createStatement()) {
                    statement.setQueryTimeout(5);
                    try (var result = statement.executeQuery(IDENTITY_SQL)) {
                        if (!result.next() || !DATABASE.equals(result.getString(1))
                                || !USERNAME.equals(result.getString(2))
                                || !HOST.equals(result.getString(3)) || PORT != result.getInt(4)) {
                            throw rejected(RejectionCategory.IDENTITY);
                        }
                    }
                }
                return connection;
            } catch (GuardRejection failure) {
                if (connection != null) {
                    if (transactionStarted) try { connection.rollback(); } catch (SQLException ignored) { }
                    try { connection.close(); } catch (SQLException ignored) { }
                }
                throw failure;
            } catch (SQLException | RuntimeException failure) {
                if (connection != null) {
                    if (transactionStarted) try { connection.rollback(); } catch (SQLException ignored) { }
                    try { connection.close(); } catch (SQLException ignored) { }
                }
                throw rejected(RejectionCategory.CONNECTION);
            }
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            throw new SQLException("Migration test rejected: CONFIGURATION; details withheld");
        }
    }
}
