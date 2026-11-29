package com.qaryati.heritage;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.*;
import com.qaryati.heritage.repository.*;
import java.lang.reflect.ParameterizedType;
import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.data.repository.query.Param;
import static org.junit.jupiter.api.Assertions.*;

/** Query contracts plus real Hibernate semantic validation using offline metadata, never SQL execution.
 * No Spring application, datasource or Flyway is initialized. The provider fails before any JDBC access. */
class PublicHeritageRepositoryContractTest {
    static final NoJdbcConnections NO_JDBC = new NoJdbcConnections();
    static StandardServiceRegistry registry;
    static SessionFactoryImplementor metadataFactory;

    @BeforeAll static void offlineHibernateMetadata() {
        registry = new StandardServiceRegistryBuilder().clearSettings()
                .applySetting(org.hibernate.cfg.JdbcSettings.ALLOW_METADATA_ON_BOOT, false)
                .applySetting("hibernate.dialect", org.hibernate.dialect.PostgreSQLDialect.class)
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .applySetting("jakarta.persistence.schema-generation.database.action", "none")
                .addService(ConnectionProvider.class, NO_JDBC).build();
        metadataFactory = (SessionFactoryImplementor) new MetadataSources(registry)
                .addAnnotatedClass(VillageHistory.class).addAnnotatedClass(HistoricalEvent.class)
                .addAnnotatedClass(HeritageSite.class).addAnnotatedClass(CulturalHeritage.class)
                .buildMetadata().buildSessionFactory();
        assertEquals(0, NO_JDBC.requests);
    }

    @AfterAll static void closeOfflineMetadata() {
        try { if (metadataFactory != null) metadataFactory.close(); }
        finally { if (registry != null) StandardServiceRegistryBuilder.destroy(registry); }
        assertEquals(0, NO_JDBC.requests, "Offline validation must never request a JDBC connection");
    }

    private static final class NoJdbcConnections implements ConnectionProvider {
        int requests;
        @Override public Connection getConnection() {
            requests++;
            throw new AssertionError("JDBC access is forbidden in offline query validation");
        }
        @Override public void closeConnection(Connection connection) {
            throw new AssertionError("No JDBC connection may exist in offline query validation");
        }
        @Override public boolean supportsAggressiveRelease() { return false; }
        @Override public boolean isUnwrappableAs(Class<?> type) { return type.isInstance(this); }
        @Override public <T> T unwrap(Class<T> type) {
            if (type.isInstance(this)) return type.cast(this);
            throw new IllegalArgumentException("Not a JDBC datasource");
        }
    }

    static Stream<Arguments> queries() {
        return Stream.of(
                Arguments.of(VillageHistoryRepository.class, "findPublicOverviewByVillageId", "VillageHistory", PublicHistoricalOverviewResponse.class, List.of("overview")),
                Arguments.of(HistoricalEventRepository.class, "findPublicEventsByVillageId", "HistoricalEvent", PublicHistoricalEventResponse.class,
                        List.of("title", "description", "eventDate", "yearFrom", "yearTo", "datePrecision")),
                Arguments.of(HeritageSiteRepository.class, "findPublicSitesByVillageId", "HeritageSite", PublicHeritageSiteResponse.class, List.of("name", "siteType", "description")),
                Arguments.of(CulturalHeritageRepository.class, "findPublicCultureByVillageId", "CulturalHeritage", PublicCulturalHeritageResponse.class, List.of("name", "heritageType", "description")));
    }

    @ParameterizedTest @MethodSource("queries")
    void projectionSelectAndCountHaveTheSameMandatoryVillageAndVerifiedPredicates(Class<?> repository,
            String name, String entity, Class<?> dto, List<String> fields) throws Exception {
        boolean singleton = dto == PublicHistoricalOverviewResponse.class;
        var method = singleton ? repository.getMethod(name, Long.class) : repository.getMethod(name, Long.class, Pageable.class);
        var query = method.getAnnotation(Query.class);
        assertNotNull(query);
        String predicate = "from " + entity + " e where e.villageId = :villageId and e.verificationStatus = com.qaryati.heritage.entity.VerificationStatus.VERIFIED";
        String expected = "select new " + dto.getName() + "(" + fields.stream().map(f -> "e." + f).collect(java.util.stream.Collectors.joining(", ")) + ") " + predicate;
        assertEquals(normalize(expected), normalize(query.value()));
        assertEquals("villageId", method.getParameters()[0].getAnnotation(Param.class).value());
        var returnType = (ParameterizedType) method.getGenericReturnType();
        assertEquals(singleton ? Optional.class : Page.class, returnType.getRawType());
        assertEquals(dto, returnType.getActualTypeArguments()[0]);
        // Hibernate resolves entity paths, enum literals and constructor argument compatibility here.
        assertNotNull(metadataFactory.getQueryEngine().getHqlTranslator().translate(query.value(), dto));
        if (singleton) assertTrue(query.countQuery().isEmpty());
        else {
            assertEquals("select count(e) " + predicate, normalize(query.countQuery()));
            String ordered = QueryUtils.applySorting(query.value(), Sort.by("id").ascending(), "e");
            assertTrue(normalize(ordered).endsWith("order by e.id asc"));
            assertNotNull(metadataFactory.getQueryEngine().getHqlTranslator().translate(ordered, dto));
            assertNotNull(metadataFactory.getQueryEngine().getHqlTranslator().translate(query.countQuery(), Long.class));
        }
        assertFalse(query.nativeQuery());
    }

    @ParameterizedTest @MethodSource("queries")
    void publicDtoComponentsExactlyMatchTheApprovedProjectionAndIncludeNullKeys(Class<?> repository,
            String name, String entity, Class<?> dto, List<String> fields) throws Exception {
        assertTrue(dto.isRecord());
        assertEquals(fields, Arrays.stream(dto.getRecordComponents()).map(c -> c.getName()).toList());
        assertEquals(JsonInclude.Include.ALWAYS, dto.getAnnotation(JsonInclude.class).value());
        var entityClass = Class.forName("com.qaryati.heritage.entity." + entity);
        for (var component : dto.getRecordComponents())
            assertEquals(entityClass.getDeclaredField(component.getName()).getType(), component.getType());
        assertTrue(Arrays.stream(dto.getRecordComponents()).noneMatch(component ->
                component.getType().getName().startsWith("com.qaryati.dataquality") || component.getName().contains("Id")));
    }

    @Test void pageEnvelopeMatchesPublicPopulationWithoutAddingProtectedMetadata() {
        assertEquals(List.of("content", "page", "size", "totalElements", "totalPages"), Arrays.stream(
                PublicHeritagePageResponse.class.getRecordComponents()).map(component -> component.getName()).toList());
    }

    private static String normalize(String query) { return query.replaceAll("\\s+", " ").replaceAll("\\( ", "(").strip(); }
}
