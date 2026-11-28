package com.qaryati.village.service;

import com.qaryati.common.exception.DuplicateResourceException;
import com.qaryati.common.exception.ResourceNotFoundException;
import com.qaryati.dataquality.api.AuditAction;
import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.village.dto.*;
import com.qaryati.village.entity.*;
import com.qaryati.village.mapper.VillageMapper;
import com.qaryati.village.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VillageServiceTest {
    private VillageRepository repository;
    private GovernorateRepository governorates;
    private LocalAuthorityRepository authorities;
    private Clock clock;
    private AuditWriter audits;
    private VillageService service;
    private final VillageMapper mapper = new VillageMapper();
    private Governorate governorate;
    private LocalAuthority authority;
    private Village village;
    private static final Instant NOW = Instant.parse("2026-11-04T12:00:00.123456789Z");
    private static final Instant MICROS = NOW.truncatedTo(ChronoUnit.MICROS);
    private static final Instant OLD = Instant.parse("2026-01-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        repository = mock(VillageRepository.class);
        governorates = mock(GovernorateRepository.class);
        authorities = mock(LocalAuthorityRepository.class);
        audits = mock(AuditWriter.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        service = new VillageService(repository, governorates, authorities, mapper, clock, audits);
        governorate = governorate(10L);
        authority = authority(20L, governorate);
        village = new Village();
        village.setId(1L);
        village.setGovernorate(governorate);
        village.setLocalAuthority(authority);
        village.setStatus(VillageStatus.DRAFT);
        village.setCreatedAt(OLD);
        village.setUpdatedAt(OLD);
        mapper.updateEntity(request(10L, 20L), village);
    }

    private Governorate governorate(Long id) {
        var value = new Governorate();
        value.setId(id);
        return value;
    }

    private LocalAuthority authority(Long id, Governorate parent) {
        var value = new LocalAuthority();
        value.setId(id);
        value.setGovernorate(parent);
        return value;
    }

    private VillageRequest request(Long governorateId, Long authorityId) {
        return new VillageRequest(governorateId, authorityId, "  Arabic  ", "  English  ",
                "Origin", "Location", new BigDecimal("32.123456"), new BigDecimal("35.654321"),
                new BigDecimal("-430.25"), new BigDecimal("12.345"));
    }

    private void parents() {
        when(governorates.findById(10L)).thenReturn(Optional.of(governorate));
        when(authorities.findById(20L)).thenReturn(Optional.of(authority));
    }

    private void locked() {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(village));
    }

    private void saving() {
        when(repository.saveAndFlush(any(Village.class))).thenAnswer(call -> call.getArgument(0));
    }

    private ResponseStatusException status(int expected, org.junit.jupiter.api.function.Executable action) {
        var failure = assertThrows(ResponseStatusException.class, action);
        assertEquals(expected, failure.getStatusCode().value());
        return failure;
    }

    private void unchanged(VillageResponse before) {
        assertEquals(before, mapper.toResponse(village));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(clock);
    }

    // Applies to every test, including rejection paths and archive operations.
    @AfterEach
    void neverUsesPhysicalDeleteOrUnboundedListing() {
        var forbidden = mockingDetails(repository).getInvocations().stream()
                .map(call -> call.getMethod().getName())
                .filter(name -> name.startsWith("delete")).toList();
        for (var call : mockingDetails(repository).getInvocations()) {
            if (call.getMethod().getName().equals("findAll")) {
                assertEquals(2, call.getArguments().length);
                assertInstanceOf(Specification.class, call.getArgument(0));
                assertTrue(((Pageable) call.getArgument(1)).isPaged());
            }
        }
        assertTrue(forbidden.isEmpty(), forbidden.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void createsWithResolvedParentsAndExactEditableValues(boolean withAuthority) {
        parents();
        var request = request(10L, withAuthority ? 20L : null);
        when(repository.saveAndFlush(any(Village.class))).thenAnswer(call -> {
            Village created = call.getArgument(0);
            assertNull(created.getId());
            assertSame(governorate, created.getGovernorate());
            assertSame(withAuthority ? authority : null, created.getLocalAuthority());
            assertEquals(VillageStatus.DRAFT, created.getStatus());
            assertNull(created.getArchivedAt());
            assertEquals(MICROS, created.getCreatedAt());
            assertEquals(MICROS, created.getUpdatedAt());
            assertEditable(request, created);
            created.setId(77L);
            return created;
        });
        var response = service.create(request);
        assertEquals(77L, response.id());
        assertEquals(10L, response.governorateId());
        assertEquals(withAuthority ? 20L : null, response.localAuthorityId());
        assertEquals("  Arabic  ", response.nameAr());
        assertEquals("  English  ", response.nameEn());
        var order = inOrder(governorates, authorities, repository, clock, audits);
        order.verify(governorates).findById(10L);
        if (withAuthority) order.verify(authorities).findById(20L);
        order.verify(repository).existsByGovernorateAndNameAr(governorate, request.nameAr());
        order.verify(clock).instant();
        order.verify(repository).saveAndFlush(any());
        order.verify(audits).recordVillage(eq(77L), eq(AuditAction.CREATE), isNull(),
                argThat(snapshot -> snapshot.governorateId().equals(10L)
                        && Objects.equals(snapshot.localAuthorityId(), withAuthority ? 20L : null)
                        && snapshot.status().equals("DRAFT")));
        verifyNoMoreInteractions(repository, clock);
        if (!withAuthority) verifyNoInteractions(authorities);
    }

    @ParameterizedTest
    @ValueSource(strings = {"governorate", "authority", "mismatch", "duplicate"})
    void createBusinessFailuresDoNotPersist(String condition) {
        var request = request(10L, 20L);
        if (!condition.equals("governorate")) parents();
        if (condition.equals("authority")) when(authorities.findById(20L)).thenReturn(Optional.empty());
        if (condition.equals("mismatch")) authority.setGovernorate(governorate(99L));
        if (condition.equals("duplicate"))
            when(repository.existsByGovernorateAndNameAr(governorate, request.nameAr())).thenReturn(true);
        switch (condition) {
            case "governorate" -> {
                assertEquals("Governorate with id 10 not found",
                        assertThrows(ResourceNotFoundException.class, () -> service.create(request)).getMessage());
                verifyNoInteractions(authorities, repository);
            }
            case "authority" -> {
                assertEquals("LocalAuthority with id 20 not found",
                        assertThrows(ResourceNotFoundException.class, () -> service.create(request)).getMessage());
                verifyNoInteractions(repository);
            }
            case "mismatch" -> {
                status(400, () -> service.create(request));
                verifyNoInteractions(repository);
            }
            default -> {
                assertThrows(DuplicateResourceException.class, () -> service.create(request));
                verify(repository).existsByGovernorateAndNameAr(governorate, request.nameAr());
                verifyNoMoreInteractions(repository);
            }
        }
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(clock);
        verifyNoInteractions(audits);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void readsActiveOrArchivedWithoutLockOrWrite(boolean archived) {
        if (archived) village.setArchivedAt(OLD);
        when(repository.findById(1L)).thenReturn(Optional.of(village));
        assertEquals(mapper.toResponse(village), service.getById(1L));
        verify(repository).findById(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void missingReadIsNotFound() {
        assertEquals("Village with id 1 not found",
                assertThrows(ResourceNotFoundException.class, () -> service.getById(1L)).getMessage());
        verify(repository).findById(1L);
        verifyNoMoreInteractions(repository);
    }

    static Stream<Object[]> invalidIds() {
        return Stream.of("read", "update", "archive").flatMap(operation ->
                Stream.of(null, 0L, -1L).map(id -> new Object[]{operation, id}));
    }

    @ParameterizedTest
    @MethodSource("invalidIds")
    void invalidIdsAreRejectedBeforeRepositoryAccess(String operation, Long id) {
        status(400, () -> {
            switch (operation) {
                case "read" -> service.getById(id);
                case "update" -> service.update(id, request(10L, 20L));
                default -> service.archive(id);
            }
        });
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @CsvSource({"0,1", "0,100", "2,20", "2147483647,1"})
    void activePageIsBoundedIdSortedAndPreservesMetadata(int page, int size) {
        var pageable = PageRequest.of(page, size);
        var source = new PageImpl<>(List.of(village), pageable, pageable.getOffset() + size + 7);
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(source);
        var result = service.getActive(page, size);
        assertEquals(List.of(mapper.toResponse(village)), result.getContent());
        assertEquals(source.getNumber(), result.getNumber());
        assertEquals(source.getSize(), result.getSize());
        assertEquals(source.getTotalElements(), result.getTotalElements());
        assertEquals(source.getTotalPages(), result.getTotalPages());
        verify(repository).findAll(any(Specification.class), argThat((Pageable value) ->
                value.isPaged() && value.getPageNumber() == page && value.getPageSize() == size
                        && value.getSort().equals(Sort.by("id"))));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void emptyPageRemainsEmptyWithOriginalTotal() {
        var source = new PageImpl<Village>(List.of(), PageRequest.of(3, 20), 2);
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(source);
        var result = service.getActive(3, 20);
        assertTrue(result.isEmpty());
        assertEquals(2, result.getTotalElements());
        assertEquals(3, result.getNumber());
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,-1", "0,101", "2147483647,2", "2147483647,100"})
    void invalidPaginationDoesNotAccessRepository(int page, int size) {
        status(400, () -> service.getActive(page, size));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @CsvSource({"id,asc", "id,DESC", "nameAr,asc", "nameAr,desc", "nameEn,asc", "nameEn,DESC",
            "createdAt,asc", "createdAt,desc", "updatedAt,asc", "updatedAt,desc"})
    void allowlistedSortHasDeterministicIdTieBreaker(String field, String direction) {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        service.getActive(0, 20, null, null, null, null, field, direction);
        Sort expected = Sort.by(Sort.Direction.fromString(direction), field);
        if (!field.equals("id")) expected = expected.and(Sort.by("id"));
        var captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(Specification.class), captor.capture());
        assertEquals(expected, captor.getValue().getSort());
    }

    static Stream<Arguments> invalidFilters() {
        return Stream.of(
                Arguments.of("x".repeat(181), null, null, null, "id", "asc"),
                Arguments.of(null, 0L, null, null, "id", "asc"),
                Arguments.of(null, -1L, null, null, "id", "asc"),
                Arguments.of(null, null, 0L, null, "id", "asc"),
                Arguments.of(null, null, -1L, null, "id", "asc"),
                Arguments.of(null, null, null, "verified", "id", "asc"),
                Arguments.of(null, null, null, "UNKNOWN", "id", "asc"),
                Arguments.of(null, null, null, null, "governorate.nameAr", "asc"),
                Arguments.of(null, null, null, null, "id desc", "asc"),
                Arguments.of(null, null, null, null, "id", "sideways"));
    }

    @ParameterizedTest
    @MethodSource("invalidFilters")
    void invalidFiltersStopBeforeRepository(String search, Long governorateId, Long authorityId,
                                            String statusValue, String field, String direction) {
        status(400, () -> service.getActive(0, 20, search, governorateId, authorityId, statusValue, field, direction));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @EnumSource(VillageStatus.class)
    @SuppressWarnings("unchecked")
    void combinedFiltersUseActiveAndNameOrWithoutParentLookups(VillageStatus state) {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        assertTrue(service.getActive(0, 20, "  A%_!  ", 10L, 20L, state.name(), "id", "asc").isEmpty());
        var captor = ArgumentCaptor.forClass(Specification.class);
        verify(repository).findAll(captor.capture(), any(Pageable.class));
        var root = mock(jakarta.persistence.criteria.Root.class, RETURNS_DEEP_STUBS);
        var cb = mock(jakarta.persistence.criteria.CriteriaBuilder.class);
        captor.getValue().toPredicate(root, null, cb);
        verify(cb).isNull(root.get("archivedAt"));
        verify(cb).equal(root.get("governorate").get("id"), 10L);
        verify(cb).equal(root.get("localAuthority").get("id"), 20L);
        verify(cb).equal(root.get("status"), state);
        verify(cb).like(root.get("nameAr"), "%A!%!_!!%", '!');
        verify(cb).like(cb.lower(root.get("nameEn")), "%a!%!_!!%", '!');
        verify(cb).or((jakarta.persistence.criteria.Predicate) null, null);
        var predicates = ArgumentCaptor.forClass(jakarta.persistence.criteria.Predicate[].class);
        verify(cb).and(predicates.capture());
        assertEquals(5, predicates.getValue().length);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t\n"})
    @SuppressWarnings("unchecked")
    void emptySearchBuildsOnlyArchivePredicateAndBlankSortUsesDefaults(String search) {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        service.getActive(0, 20, search, null, null, "", "", "");
        var captor = ArgumentCaptor.forClass(Specification.class);
        verify(repository).findAll(captor.capture(), eq(PageRequest.of(0, 20, Sort.by("id"))));
        var root = mock(jakarta.persistence.criteria.Root.class);
        var cb = mock(jakarta.persistence.criteria.CriteriaBuilder.class);
        captor.getValue().toPredicate(root, null, cb);
        verify(cb).isNull(root.get("archivedAt"));
        var predicates = ArgumentCaptor.forClass(jakarta.persistence.criteria.Predicate[].class);
        verify(cb).and(predicates.capture());
        assertEquals(1, predicates.getValue().length);
        verifyNoMoreInteractions(cb);
    }

    @Test
    void searchLengthIsCheckedAfterTrimming() {
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        assertDoesNotThrow(() -> service.getActive(0, 20, "  " + "x".repeat(180) + "  ",
                Long.MAX_VALUE, Long.MAX_VALUE, null, null, null));
        verifyNoInteractions(governorates, authorities);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "archived", "UNDER_REVIEW", "VERIFIED", "REJECTED"})
    void updateLifecycleGuardsRunBeforeParentResolution(String condition) {
        var before = mapper.toResponse(village);
        if (!condition.equals("missing")) locked();
        if (condition.equals("archived")) village.setArchivedAt(OLD);
        else if (!condition.equals("missing")) village.setStatus(VillageStatus.valueOf(condition));
        before = mapper.toResponse(village);
        if (condition.equals("missing"))
            assertThrows(ResourceNotFoundException.class, () -> service.update(1L, request(10L, 20L)));
        else status(409, () -> service.update(1L, request(10L, 20L)));
        unchanged(before);
        verify(repository).findByIdForUpdate(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities);
    }

    @ParameterizedTest
    @ValueSource(strings = {"governorate", "reassignment", "authority", "mismatch", "duplicate"})
    void updateBusinessFailuresDoNotMutateOrSave(String condition) {
        locked();
        parents();
        var before = mapper.toResponse(village);
        Long requestedGovernorate = 10L;
        if (condition.equals("governorate")) when(governorates.findById(10L)).thenReturn(Optional.empty());
        if (condition.equals("reassignment")) {
            requestedGovernorate = 99L;
            when(governorates.findById(99L)).thenReturn(Optional.of(governorate(99L)));
        }
        if (condition.equals("authority")) when(authorities.findById(20L)).thenReturn(Optional.empty());
        if (condition.equals("mismatch")) {
            // Return a different authority; do not mutate the Village's existing authority.
            when(authorities.findById(20L)).thenReturn(Optional.of(authority(20L, governorate(99L))));
        }
        var request = request(requestedGovernorate, 20L);
        if (condition.equals("duplicate"))
            when(repository.existsByGovernorateAndNameArAndIdNot(governorate, request.nameAr(), 1L))
                    .thenReturn(true);
        switch (condition) {
            case "governorate", "authority" ->
                    assertThrows(ResourceNotFoundException.class, () -> service.update(1L, request));
            case "reassignment" -> status(409, () -> service.update(1L, request));
            case "mismatch" -> status(400, () -> service.update(1L, request));
            default -> assertThrows(DuplicateResourceException.class, () -> service.update(1L, request));
        }
        unchanged(before);
        var order = inOrder(repository, governorates, authorities);
        order.verify(repository).findByIdForUpdate(1L);
        order.verify(governorates).findById(requestedGovernorate);
        if (condition.equals("governorate") || condition.equals("reassignment")) {
            verifyNoInteractions(authorities);
        } else {
            order.verify(authorities).findById(20L);
        }
        if (condition.equals("duplicate"))
            order.verify(repository).existsByGovernorateAndNameArAndIdNot(governorate, request.nameAr(), 1L);
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"assign", "change", "clear", "retain"})
    void updateReplacesScalarsPreservesLifecycleAndResolvesAuthority(String operation) {
        locked();
        parents();
        saving();
        if (operation.equals("assign")) village.setLocalAuthority(null);
        Long authorityId = operation.equals("clear") ? null : operation.equals("change") ? 21L : 20L;
        var replacement = authority(21L, governorate);
        when(authorities.findById(21L)).thenReturn(Optional.of(replacement));
        var request = new VillageRequest(10L, authorityId, "Replacement", null, null, "New place",
                null, null, null, null);
        var before = mapper.toResponse(village);
        var result = service.update(1L, request);
        assertEditable(request, village);
        assertSame(governorate, village.getGovernorate());
        assertSame(authorityId == null ? null : authorityId == 21L ? replacement : authority,
                village.getLocalAuthority());
        assertEquals(before.id(), result.id());
        assertEquals(before.createdAt(), result.createdAt());
        assertEquals(before.archivedAt(), result.archivedAt());
        assertEquals(before.status(), result.status());
        assertEquals(MICROS, result.updatedAt());
        verify(repository).findByIdForUpdate(1L);
        verify(repository).existsByGovernorateAndNameArAndIdNot(governorate, request.nameAr(), 1L);
        verify(repository).saveAndFlush(same(village));
        verify(audits).recordVillage(eq(1L), eq(AuditAction.UPDATE),
                argThat(snapshot -> snapshot.nameAr().equals("  Arabic  ") && snapshot.status().equals("DRAFT")),
                argThat(snapshot -> snapshot.nameAr().equals("Replacement") && snapshot.status().equals("DRAFT")));
        verifyNoMoreInteractions(repository);
        verify(clock).instant();
        verifyNoMoreInteractions(clock);
        if (authorityId == null) verifyNoInteractions(authorities);
    }

    @Test
    void identicalPutRetainsSelfNameAndStillRefreshesTimestamp() {
        locked();
        parents();
        saving();
        var before = mapper.toResponse(village);
        var result = service.update(1L, request(10L, 20L));
        assertEquals(before.nameAr(), result.nameAr());
        assertEquals(before.nameEn(), result.nameEn());
        assertEquals(before.latitude(), result.latitude());
        assertEquals(MICROS, result.updatedAt());
        assertNotEquals(before.updatedAt(), result.updatedAt());
        verify(repository).existsByGovernorateAndNameArAndIdNot(governorate, before.nameAr(), 1L);
    }

    @ParameterizedTest
    @EnumSource(VillageStatus.class)
    void archivesEveryStatusWithoutChangingDomainOrRelationships(VillageStatus status) {
        locked();
        saving();
        village.setStatus(status);
        var before = mapper.toResponse(village);
        service.archive(1L);
        var after = mapper.toResponse(village);
        assertEquals(MICROS, after.archivedAt());
        assertEquals(MICROS, after.updatedAt());
        assertEquals(new VillageResponse(before.id(), before.governorateId(), before.localAuthorityId(),
                before.nameAr(), before.nameEn(), before.nameOrigin(), before.locationDescription(),
                before.latitude(), before.longitude(), before.elevationM(), before.areaKm2(),
                before.status(), before.createdAt(), MICROS, MICROS), after);
        assertSame(governorate, village.getGovernorate());
        assertSame(authority, village.getLocalAuthority());
        var order = inOrder(repository, clock, audits);
        order.verify(repository).findByIdForUpdate(1L);
        order.verify(clock).instant();
        order.verify(repository).saveAndFlush(same(village));
        order.verify(audits).recordVillage(eq(1L), eq(AuditAction.DELETE),
                argThat(snapshot -> snapshot.status().equals(status.name()) && snapshot.governorateId().equals(10L)), isNull());
        verifyNoMoreInteractions(repository, clock);
        verifyNoInteractions(governorates, authorities);
    }

    @Test
    void repeatedArchiveDoesNotReadClockMutateOrSave() {
        locked();
        village.setArchivedAt(OLD);
        var before = mapper.toResponse(village);
        service.archive(1L);
        unchanged(before);
        verify(repository).findByIdForUpdate(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities);
        verifyNoInteractions(audits);
    }

    @Test
    void missingArchiveIsNotFound() {
        assertThrows(ResourceNotFoundException.class, () -> service.archive(1L));
        verify(repository).findByIdForUpdate(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(clock, governorates, authorities);
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update", "archive"})
    void integrityFailuresAreSanitizedAndNotRetried(String operation) {
        parents();
        locked();
        when(repository.saveAndFlush(any())).thenThrow(
                new DataIntegrityViolationException("PRIVATE SQL TABLE AND CONNECTION DETAILS"));
        var failure = status(409, () -> {
            switch (operation) {
                case "create" -> service.create(request(10L, 20L));
                case "update" -> service.update(1L, request(10L, 20L));
                default -> service.archive(1L);
            }
        });
        assertEquals("Village write conflicts with database constraints", failure.getReason());
        assertFalse(failure.toString().contains("PRIVATE"));
        assertNull(failure.getCause());
        var order = inOrder(repository);
        if (!operation.equals("create")) order.verify(repository).findByIdForUpdate(1L);
        if (operation.equals("create"))
            order.verify(repository).existsByGovernorateAndNameAr(governorate, "  Arabic  ");
        if (operation.equals("update"))
            order.verify(repository).existsByGovernorateAndNameArAndIdNot(governorate, "  Arabic  ", 1L);
        order.verify(repository).saveAndFlush(any());
        order.verifyNoMoreInteractions();
        verifyNoInteractions(audits);
    }

    @ParameterizedTest
    @ValueSource(strings = {"update", "archive"})
    void lockFailuresPropagateWithoutMutationOrFurtherCalls(String operation) {
        var failure = new CannotAcquireLockException("Lock unavailable");
        when(repository.findByIdForUpdate(1L)).thenThrow(failure);
        var before = mapper.toResponse(village);
        assertSame(failure, assertThrows(CannotAcquireLockException.class, () -> {
            if (operation.equals("update")) service.update(1L, request(10L, 20L));
            else service.archive(1L);
        }));
        unchanged(before);
        verify(repository).findByIdForUpdate(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities);
    }

    @Test
    void declaresReadOnlyReadsAndTransactionalWrites() throws Exception {
        for (var method : VillageService.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
            var annotation = method.getAnnotation(Transactional.class);
            assertNotNull(annotation, method.getName());
            boolean read = Set.of("getById", "getActive", "getPublicActive", "getPublicById").contains(method.getName());
            assertEquals(read, annotation.readOnly(), method.getName());
            assertEquals(org.springframework.transaction.annotation.Propagation.REQUIRED,
                    annotation.propagation());
        }
        assertNull(VillageService.class.getAnnotation(Transactional.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void publicPageCombinesVerifiedActiveVisibilityAndFiltersBeforePaging() {
        village.setStatus(VillageStatus.VERIFIED);
        var pageable = PageRequest.of(2, 20, Sort.by(Sort.Order.desc("nameAr"), Sort.Order.asc("id")));
        var source = new PageImpl<>(List.of(village), pageable, 73);
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(source);

        var result = service.getPublicActive(2, 20, "  A%_!  ", 10L, 20L, "nameAr", "desc");

        assertEquals(List.of(new PublicVillageResponse(1L, "  Arabic  ", "  English  ", 10L, 20L,
                new BigDecimal("32.123456"), new BigDecimal("35.654321"))), result.getContent());
        assertEquals(source.getPageable(), result.getPageable());
        assertEquals(source.getTotalElements(), result.getTotalElements());
        assertEquals(source.getTotalPages(), result.getTotalPages());

        var specification = ArgumentCaptor.forClass(Specification.class);
        verify(repository).findAll(specification.capture(), eq(pageable));
        var root = mock(jakarta.persistence.criteria.Root.class, RETURNS_DEEP_STUBS);
        var cb = mock(jakarta.persistence.criteria.CriteriaBuilder.class);
        var active = mock(jakarta.persistence.criteria.Predicate.class);
        var verified = mock(jakarta.persistence.criteria.Predicate.class);
        var governorateFilter = mock(jakarta.persistence.criteria.Predicate.class);
        var authorityFilter = mock(jakarta.persistence.criteria.Predicate.class);
        var arabicMatch = mock(jakarta.persistence.criteria.Predicate.class);
        var englishMatch = mock(jakarta.persistence.criteria.Predicate.class);
        var nameMatch = mock(jakarta.persistence.criteria.Predicate.class);
        var conjunction = mock(jakarta.persistence.criteria.Predicate.class);
        var englishName = mock(jakarta.persistence.criteria.Expression.class);
        when(cb.isNull(root.get("archivedAt"))).thenReturn(active);
        when(cb.equal(root.get("status"), VillageStatus.VERIFIED)).thenReturn(verified);
        when(cb.equal(root.get("governorate").get("id"), 10L)).thenReturn(governorateFilter);
        when(cb.equal(root.get("localAuthority").get("id"), 20L)).thenReturn(authorityFilter);
        when(cb.like(root.get("nameAr"), "%A!%!_!!%", '!')).thenReturn(arabicMatch);
        when(cb.lower(root.get("nameEn"))).thenReturn(englishName);
        when(cb.like(englishName, "%a!%!_!!%", '!')).thenReturn(englishMatch);
        when(cb.or(arabicMatch, englishMatch)).thenReturn(nameMatch);
        when(cb.and(any(jakarta.persistence.criteria.Predicate[].class))).thenReturn(conjunction);

        assertSame(conjunction, specification.getValue().toPredicate(root, null, cb));
        var predicates = ArgumentCaptor.forClass(jakarta.persistence.criteria.Predicate[].class);
        verify(cb).and(predicates.capture());
        assertEquals(5, predicates.getValue().length);
        assertEquals(Set.of(active, verified, governorateFilter, authorityFilter, nameMatch),
                new HashSet<>(Arrays.asList(predicates.getValue())));
        verify(cb).isNull(root.get("archivedAt"));
        verify(cb).equal(root.get("status"), VillageStatus.VERIFIED);
        verify(cb).equal(root.get("governorate").get("id"), 10L);
        verify(cb).equal(root.get("localAuthority").get("id"), 20L);
        verify(cb).like(root.get("nameAr"), "%A!%!_!!%", '!');
        verify(cb).lower(root.get("nameEn"));
        verify(cb).like(englishName, "%a!%!_!!%", '!');
        verify(cb).or(arabicMatch, englishMatch);
        verifyNoMoreInteractions(cb, repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void publicEmptyPagePreservesFilteredCountsAndRequestedPage() {
        var source = new PageImpl<Village>(List.of(), PageRequest.of(3, 20, Sort.by("id")), 2);
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(source);

        var result = service.getPublicActive(3, 20, null, null, null, null, null);

        assertTrue(result.isEmpty());
        assertEquals(source.getPageable(), result.getPageable());
        assertEquals(2, result.getTotalElements());
        assertEquals(source.getTotalPages(), result.getTotalPages());
        verify(repository).findAll(any(Specification.class), eq(source.getPageable()));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    static Stream<Arguments> publicSorts() {
        var allowed = Stream.of("id", "nameAr", "nameEn").flatMap(field ->
                Stream.of("asc", "DESC").map(direction -> {
                    Sort sort = Sort.by(Sort.Direction.fromString(direction), field);
                    if (!field.equals("id")) sort = sort.and(Sort.by("id"));
                    return Arguments.of(field, direction, sort);
                }));
        return Stream.concat(allowed, Stream.of(
                Arguments.of(null, null, Sort.by("id")),
                Arguments.of("", "", Sort.by("id")),
                Arguments.of(" \t", " \n", Sort.by("id"))));
    }

    @ParameterizedTest
    @MethodSource("publicSorts")
    void publicSortsAllowOnlyPublishedFieldsAndKeepStableIdTieBreaker(
            String field, String direction, Sort expected) {
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

        service.getPublicActive(0, 20, null, null, null, field, direction);

        verify(repository).findAll(any(Specification.class), eq(PageRequest.of(0, 20, expected)));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t\n"})
    @SuppressWarnings("unchecked")
    void publicBlankSearchStillRequiresBothVerifiedAndUnarchived(String search) {
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        service.getPublicActive(0, 20, search, null, null, null, null);
        var specification = ArgumentCaptor.forClass(Specification.class);
        verify(repository).findAll(specification.capture(), eq(PageRequest.of(0, 20, Sort.by("id"))));
        var root = mock(jakarta.persistence.criteria.Root.class);
        var cb = mock(jakarta.persistence.criteria.CriteriaBuilder.class);
        var active = mock(jakarta.persistence.criteria.Predicate.class);
        var verified = mock(jakarta.persistence.criteria.Predicate.class);
        when(cb.isNull(root.get("archivedAt"))).thenReturn(active);
        when(cb.equal(root.get("status"), VillageStatus.VERIFIED)).thenReturn(verified);

        specification.getValue().toPredicate(root, null, cb);

        var predicates = ArgumentCaptor.forClass(jakarta.persistence.criteria.Predicate[].class);
        verify(cb).and(predicates.capture());
        assertEquals(2, predicates.getValue().length);
        assertEquals(Set.of(active, verified), new HashSet<>(Arrays.asList(predicates.getValue())));
        verify(cb).isNull(root.get("archivedAt"));
        verify(cb).equal(root.get("status"), VillageStatus.VERIFIED);
        verifyNoMoreInteractions(cb, repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,-1", "0,101", "2147483647,2", "2147483647,100"})
    void invalidPublicPaginationStopsBeforeAnyRepositoryAccess(int page, int size) {
        status(400, () -> service.getPublicActive(page, size, null, null, null, null, null));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    static Stream<Arguments> invalidPublicFilters() {
        return Stream.of(
                Arguments.of("x".repeat(181), null, null, "id", "asc"),
                Arguments.of(null, 0L, null, "id", "asc"),
                Arguments.of(null, -1L, null, "id", "asc"),
                Arguments.of(null, null, 0L, "id", "asc"),
                Arguments.of(null, null, -1L, "id", "asc"),
                Arguments.of(null, null, null, "createdAt", "asc"),
                Arguments.of(null, null, null, "updatedAt", "asc"),
                Arguments.of(null, null, null, "status", "asc"),
                Arguments.of(null, null, null, "archivedAt", "asc"),
                Arguments.of(null, null, null, "governorate.nameAr", "asc"),
                Arguments.of(null, null, null, "id desc", "asc"),
                Arguments.of(null, null, null, "id", "sideways"));
    }

    @ParameterizedTest
    @MethodSource("invalidPublicFilters")
    void invalidPublicFiltersStopBeforeAnyRepositoryAccess(String search, Long governorateId,
            Long authorityId, String field, String direction) {
        status(400, () -> service.getPublicActive(0, 20, search, governorateId, authorityId, field, direction));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void publicDetailUsesOnlyRestrictedQueryAndWhitelistedNullableProjection(boolean optionalValues) {
        village.setStatus(VillageStatus.VERIFIED);
        if (!optionalValues) {
            village.setNameEn(null);
            village.setLocalAuthority(null);
            village.setLatitude(null);
            village.setLongitude(null);
            village.setNameOrigin(null);
            village.setElevationM(null);
            village.setAreaKm2(null);
        }
        when(repository.findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED))
                .thenReturn(Optional.of(village));

        PublicVillageDetailResponse result = service.getPublicById(1L);

        assertEquals(new PublicVillageDetailResponse(1L, "  Arabic  ", optionalValues ? "  English  " : null,
                10L, optionalValues ? 20L : null,
                optionalValues ? new BigDecimal("32.123456") : null,
                optionalValues ? new BigDecimal("35.654321") : null,
                optionalValues ? "Origin" : null,
                "Location",
                optionalValues ? new BigDecimal("-430.25") : null,
                optionalValues ? new BigDecimal("12.345") : null), result);
        assertTrue(PublicVillageDetailResponse.class.isRecord());
        assertEquals(List.of("id", "nameAr", "nameEn", "governorateId", "localAuthorityId", "latitude", "longitude",
                        "nameOrigin", "locationDescription", "elevationM", "areaKm2"),
                Arrays.stream(PublicVillageDetailResponse.class.getRecordComponents()).map(component -> component.getName()).toList());
        assertEquals(List.of(Long.class, String.class, String.class, Long.class, Long.class, BigDecimal.class,
                        BigDecimal.class, String.class, String.class, BigDecimal.class, BigDecimal.class),
                Arrays.stream(PublicVillageDetailResponse.class.getRecordComponents()).map(component -> component.getType()).toList());
        assertEquals(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS,
                PublicVillageDetailResponse.class.getAnnotation(com.fasterxml.jackson.annotation.JsonInclude.class).value());
        assertEquals(List.of("id", "nameAr", "nameEn", "governorateId", "localAuthorityId", "latitude", "longitude"),
                Arrays.stream(PublicVillageResponse.class.getRecordComponents()).map(component -> component.getName()).toList());
        verify(repository).findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void publicMissingAndHiddenDetailsShareNotFoundAndNeverFallBackToEditorialLookup() {
        assertEquals("Village with id 1 not found",
                assertThrows(ResourceNotFoundException.class, () -> service.getPublicById(1L)).getMessage());
        verify(repository).findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void publicProjectionReadsParentProxyIdentifiersWithoutInitializingParents() {
        var governorateProxy = mock(Governorate.class,
                withSettings().extraInterfaces(org.hibernate.proxy.HibernateProxy.class));
        var authorityProxy = mock(LocalAuthority.class,
                withSettings().extraInterfaces(org.hibernate.proxy.HibernateProxy.class));
        var governorateIdentifier = mock(org.hibernate.proxy.LazyInitializer.class);
        var authorityIdentifier = mock(org.hibernate.proxy.LazyInitializer.class);
        when(((org.hibernate.proxy.HibernateProxy) governorateProxy).getHibernateLazyInitializer())
                .thenReturn(governorateIdentifier);
        when(((org.hibernate.proxy.HibernateProxy) authorityProxy).getHibernateLazyInitializer())
                .thenReturn(authorityIdentifier);
        when(governorateIdentifier.getInternalIdentifier()).thenReturn(10L);
        when(authorityIdentifier.getInternalIdentifier()).thenReturn(20L);
        village.setGovernorate(governorateProxy);
        village.setLocalAuthority(authorityProxy);
        village.setStatus(VillageStatus.VERIFIED);
        when(repository.findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED))
                .thenReturn(Optional.of(village));

        var result = service.getPublicById(1L);

        assertEquals(10L, result.governorateId());
        assertEquals(20L, result.localAuthorityId());
        verify((org.hibernate.proxy.HibernateProxy) governorateProxy).getHibernateLazyInitializer();
        verify((org.hibernate.proxy.HibernateProxy) authorityProxy).getHibernateLazyInitializer();
        verify(governorateIdentifier).getInternalIdentifier();
        verify(authorityIdentifier).getInternalIdentifier();
        verify(repository).findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED);
        verifyNoMoreInteractions(repository, governorateProxy, authorityProxy, governorateIdentifier, authorityIdentifier);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void invalidPublicDetailIdsStopBeforeAnyRepositoryAccess(Long id) {
        status(400, () -> service.getPublicById(id));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @ValueSource(strings = {"page", "detail"})
    void publicInfrastructureFailuresPropagateWithoutFallback(String operation) {
        var failure = new org.springframework.dao.DataAccessResourceFailureException("Unavailable");
        if (operation.equals("page")) {
            when(repository.findAll(any(Specification.class), any(Pageable.class))).thenThrow(failure);
            assertSame(failure, assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                    () -> service.getPublicActive(0, 20, null, null, null, null, null)));
            verify(repository).findAll(any(Specification.class), eq(PageRequest.of(0, 20, Sort.by("id"))));
        } else {
            when(repository.findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED)).thenThrow(failure);
            assertSame(failure, assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                    () -> service.getPublicById(1L)));
            verify(repository).findByIdAndStatusAndArchivedAtIsNull(1L, VillageStatus.VERIFIED);
        }
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    @Test
    void publicDetailDerivedQueryRequiresIdAndVerifiedStatusAndNullArchive() throws Exception {
        var method = VillageRepository.class.getMethod("findByIdAndStatusAndArchivedAtIsNull", Long.class, VillageStatus.class);
        assertNull(method.getAnnotation(org.springframework.data.jpa.repository.Query.class));
        var tree = new org.springframework.data.repository.query.parser.PartTree(method.getName(), Village.class);
        var alternatives = tree.stream().toList();
        assertEquals(1, alternatives.size());
        var parts = alternatives.getFirst().stream().toList();
        assertEquals(3, parts.size());
        assertEquals(Map.of(
                "id", org.springframework.data.repository.query.parser.Part.Type.SIMPLE_PROPERTY,
                "status", org.springframework.data.repository.query.parser.Part.Type.SIMPLE_PROPERTY,
                "archivedAt", org.springframework.data.repository.query.parser.Part.Type.IS_NULL),
                parts.stream().collect(java.util.stream.Collectors.toMap(
                        part -> part.getProperty().toDotPath(), part -> part.getType())));
        verifyNoInteractions(repository, governorates, authorities, clock);
    }

    @ParameterizedTest
    @EnumSource(VillageStatus.class)
    void editorialDetailsStillIncludeEveryStatusAndArchivedRows(VillageStatus state) {
        village.setStatus(state);
        village.setArchivedAt(OLD);
        when(repository.findById(1L)).thenReturn(Optional.of(village));

        assertEquals(mapper.toResponse(village), service.getById(1L));

        verify(repository).findById(1L);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(governorates, authorities, clock);
    }

    private void assertEditable(VillageRequest request, Village value) {
        assertEquals(request.nameAr(), value.getNameAr());
        assertEquals(request.nameEn(), value.getNameEn());
        assertEquals(request.nameOrigin(), value.getNameOrigin());
        assertEquals(request.locationDescription(), value.getLocationDescription());
        assertEquals(request.latitude(), value.getLatitude());
        assertEquals(request.longitude(), value.getLongitude());
        assertEquals(request.elevationM(), value.getElevationM());
        assertEquals(request.areaKm2(), value.getAreaKm2());
    }
}
