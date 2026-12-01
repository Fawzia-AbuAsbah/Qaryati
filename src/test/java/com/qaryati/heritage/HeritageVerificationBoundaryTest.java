package com.qaryati.heritage;

import com.qaryati.heritage.dto.*;
import com.qaryati.heritage.entity.VerificationStatus;
import com.qaryati.heritage.service.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Method security and transaction interceptors with provider doubles; no Boot or datasource. */
class HeritageVerificationBoundaryTest {
    @Configuration @EnableMethodSecurity(proxyTargetClass = true)
    static class Config {
        @Bean(destroyMethod = "close") ValidatorFactory validation() { return Validation.buildDefaultValidatorFactory(); }
        @Bean HeritageVerificationFixture fixture(ValidatorFactory validation) { return new HeritageVerificationFixture(validation.getValidator()); }
        @Bean HeritageVerificationService service(HeritageVerificationFixture fixture) { return fixture.service; }
    }

    @Test void proxiedServiceRequiresAdminIndependentlyOfTheController() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var service = context.getBean(HeritageVerificationService.class);
            var fixture = context.getBean(HeritageVerificationFixture.class);
            for (var target : HeritageVerificationTarget.values()) {
                fixture.prepare(target);
                for (String denied : List.of("VIEWER", "EDITOR")) {
                    HeritageVerificationServiceTest.role(denied);
                    assertThrows(AccessDeniedException.class, () -> service.review(target, 3L));
                    assertThrows(AccessDeniedException.class, () -> service.verify(target, 3L, new VerifyHeritageRequest(fixture.token())));
                    assertThrows(AccessDeniedException.class, () -> service.reopen(target, 3L, new ReopenHeritageRequest(fixture.token(), "reason")));
                }
                HeritageVerificationServiceTest.role("ADMIN");
                service.verify(target, 3L, new VerifyHeritageRequest(fixture.token()));
                assertEquals(VerificationStatus.VERIFIED, fixture.record.getVerificationStatus());
                service.reopen(target, 3L, new ReopenHeritageRequest(fixture.token(), "reason"));
                assertEquals(VerificationStatus.DRAFT, fixture.record.getVerificationStatus());
            }
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test void writeOperationsRequestOneTransactionAndPropagateAuditFailure() throws Exception {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var attrs = new AnnotationTransactionAttributeSource();
            var review = attrs.getTransactionAttribute(HeritageVerificationService.class.getMethod("review",
                    HeritageVerificationTarget.class, Long.class), HeritageVerificationService.class);
            assertNotNull(review);
            assertTrue(review.isReadOnly());
            assertEquals(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ, review.getIsolationLevel());
            for (var target : HeritageVerificationTarget.values()) {
                for (boolean reopening : List.of(false, true)) {
                    var fixture = new HeritageVerificationFixture(validation.getValidator());
                    fixture.prepare(target);
                    if (reopening) fixture.record.verifyDraft();
                    var manager = mock(PlatformTransactionManager.class);
                    var transaction = mock(TransactionStatus.class);
                    when(manager.getTransaction(any())).thenReturn(transaction);
                    var factory = new ProxyFactory(fixture.service);
                    var interceptor = new TransactionInterceptor();
                    interceptor.setTransactionManager(manager);
                    interceptor.setTransactionAttributeSource(attrs);
                    factory.addAdvice(interceptor);
                    var service = (HeritageVerificationService) factory.getProxy();
                    HeritageVerificationServiceTest.role("ADMIN");
                    var failure = new IllegalStateException("audit failure");
                    var failingAudits = mock(com.qaryati.dataquality.api.AuditWriter.class, invocation -> { throw failure; });
                    org.springframework.test.util.ReflectionTestUtils.setField(fixture.service, "audits", failingAudits);
                    assertSame(failure, assertThrows(IllegalStateException.class, () -> {
                        if (reopening) service.reopen(target, 3L, new ReopenHeritageRequest(fixture.token(), "reason"));
                        else service.verify(target, 3L, new VerifyHeritageRequest(fixture.token()));
                    }));
                    verify(manager).rollback(transaction);
                    verify(manager, never()).commit(any());
                    var definition = org.mockito.ArgumentCaptor.forClass(org.springframework.transaction.TransactionDefinition.class);
                    verify(manager).getTransaction(definition.capture());
                    assertFalse(definition.getValue().isReadOnly());
                    assertEquals(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRED, definition.getValue().getPropagationBehavior());
                    assertEquals(1, mockingDetails(failingAudits).getInvocations().size());
                }
            }
        } finally { SecurityContextHolder.clearContext(); }
        // This proves interceptor behavior only, not PostgreSQL rollback, persistence or lock correctness.
    }
}
