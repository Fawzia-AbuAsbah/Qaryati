package com.qaryati.heritage;

import com.qaryati.heritage.repository.*;
import com.qaryati.heritage.service.PublicHeritageService;
import com.qaryati.village.api.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import static com.qaryati.heritage.PublicHeritageTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Captures Spring transaction definitions with a mocked manager; no database snapshot/concurrency proof. */
class PublicHeritageTransactionTest {
    @Test void allFourPublicReadsUseOneReadOnlyRequiredRepeatableReadBoundary() throws Exception {
        var attributes = new AnnotationTransactionAttributeSource();
        for (var section : Section.values()) {
            var villages = mock(VillageLookupApi.class);
            var histories = mock(VillageHistoryRepository.class);
            var events = mock(HistoricalEventRepository.class);
            var sites = mock(HeritageSiteRepository.class);
            var culture = mock(CulturalHeritageRepository.class);
            var manager = mock(PlatformTransactionManager.class);
            var transaction = mock(TransactionStatus.class);
            when(manager.getTransaction(any())).thenReturn(transaction);
            when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, VillageLookupStatus.VERIFIED, false)));
            stubQueries(histories, events, sites, culture);
            var interceptor = new TransactionInterceptor();
            interceptor.setTransactionManager(manager);
            interceptor.setTransactionAttributeSource(attributes);
            var factory = new ProxyFactory(new PublicHeritageService(villages, histories, events, sites, culture));
            factory.addAdvice(interceptor);
            var service = (PublicHeritageService) factory.getProxy();
            read(service, section, 7L, 0, 20);
            var definition = org.mockito.ArgumentCaptor.forClass(TransactionDefinition.class);
            verify(manager).getTransaction(definition.capture());
            assertTrue(definition.getValue().isReadOnly());
            assertEquals(TransactionDefinition.PROPAGATION_REQUIRED, definition.getValue().getPropagationBehavior());
            assertEquals(TransactionDefinition.ISOLATION_REPEATABLE_READ, definition.getValue().getIsolationLevel());
            verify(manager).commit(transaction);
            verifyNoMoreInteractions(manager);
            var order = inOrder(manager, villages, histories, events, sites, culture);
            order.verify(manager).getTransaction(any());
            order.verify(villages).findById(7L);
            switch (section) {
                case OVERVIEW -> order.verify(histories).findPublicOverviewByVillageId(7L);
                case EVENTS -> order.verify(events).findPublicEventsByVillageId(eq(7L), any());
                case SITES -> order.verify(sites).findPublicSitesByVillageId(eq(7L), any());
                case CULTURE -> order.verify(culture).findPublicCultureByVillageId(eq(7L), any());
            }
            order.verify(manager).commit(transaction);
        }
    }
}
