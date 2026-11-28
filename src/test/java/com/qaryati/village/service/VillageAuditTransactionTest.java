package com.qaryati.village.service;

import com.qaryati.dataquality.api.AuditWriter;
import com.qaryati.dataquality.api.VillageAuditSnapshot;
import com.qaryati.village.dto.VillageRequest;
import com.qaryati.village.entity.Governorate;
import com.qaryati.village.entity.LocalAuthority;
import com.qaryati.village.entity.Village;
import com.qaryati.village.entity.VillageStatus;
import com.qaryati.village.mapper.VillageMapper;
import com.qaryati.village.repository.GovernorateRepository;
import com.qaryati.village.repository.LocalAuthorityRepository;
import com.qaryati.village.repository.VillageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Verifies Spring transaction advice with mocks; it does not claim database rollback coverage. */
class VillageAuditTransactionTest {

    @Test
    void auditFailureRollsBackCreateUpdateAndSoftArchiveThroughSpringProxy() {
        var repository = mock(VillageRepository.class);
        var governorates = mock(GovernorateRepository.class);
        var authorities = mock(LocalAuthorityRepository.class);
        var audits = mock(AuditWriter.class);
        var manager = mock(PlatformTransactionManager.class);
        var transaction = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(transaction);

        var governorate = new Governorate();
        governorate.setId(10L);
        var authority = new LocalAuthority();
        authority.setId(20L);
        authority.setGovernorate(governorate);
        var existing = village(governorate, authority, 1L);

        when(governorates.findById(10L)).thenReturn(Optional.of(governorate));
        when(authorities.findById(20L)).thenReturn(Optional.of(authority));
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(any(Village.class))).thenAnswer(call -> {
            Village saved = call.getArgument(0);
            if (saved.getId() == null) saved.setId(2L);
            return saved;
        });
        doThrow(new IllegalStateException("audit failed")).when(audits).recordVillage(
                anyLong(), any(), nullable(VillageAuditSnapshot.class), nullable(VillageAuditSnapshot.class));

        var target = new VillageService(repository, governorates, authorities, new VillageMapper(),
                Clock.fixed(Instant.parse("2026-11-04T12:00:00Z"), ZoneOffset.UTC), audits);
        var factory = new ProxyFactory(target);
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        factory.addAdvice(interceptor);
        var service = (VillageService) factory.getProxy();
        var request = request();

        assertThrows(IllegalStateException.class, () -> service.create(request));
        assertThrows(IllegalStateException.class, () -> service.update(1L, request));
        assertThrows(IllegalStateException.class, () -> service.archive(1L));

        verify(manager, times(3)).rollback(transaction);
        verify(manager, never()).commit(any());
        var definitions = org.mockito.ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(manager, times(3)).getTransaction(definitions.capture());
        assertTrue(definitions.getAllValues().stream().noneMatch(TransactionDefinition::isReadOnly));
    }

    private static Village village(Governorate governorate, LocalAuthority authority, Long id) {
        var value = new Village();
        value.setId(id);
        value.setGovernorate(governorate);
        value.setLocalAuthority(authority);
        value.setNameAr("Village");
        value.setNameEn("English");
        value.setLocationDescription("Location");
        value.setStatus(VillageStatus.DRAFT);
        value.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        value.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        value.setLatitude(new BigDecimal("31.500000"));
        value.setLongitude(new BigDecimal("35.200000"));
        value.setAreaKm2(new BigDecimal("12.345"));
        return value;
    }

    private static VillageRequest request() {
        return new VillageRequest(10L, 20L, "Village", "English", null, "Location",
                new BigDecimal("31.500000"), new BigDecimal("35.200000"), null,
                new BigDecimal("12.345"));
    }
}
