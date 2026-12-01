package com.qaryati.dataquality;

import com.qaryati.QaryatiApplication;
import com.qaryati.dataquality.api.*;
import com.qaryati.dataquality.service.AuditWriterService;
import com.qaryati.dataquality.service.SourceLookupService;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import java.util.Set;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class DataQualityIntegrationArchitectureTest {
    @Test
    void verifiesBoundariesAndExposesOnlyIntegrationContracts() {
        var modules = ApplicationModules.of(QaryatiApplication.class);
        modules.verify();
        var module = modules.getModuleByName("dataquality").orElseThrow();
        assertFalse(module.isOpen());
        assertEquals(Set.of(SourceLookup.class.getName(), AuditWriter.class.getName(),
                        AuditSnapshot.class.getName(), AuditAction.class.getName(),
                        EventSourceLinks.class.getName(), HistoricalEventAuditSnapshot.class.getName(),
                        VillageHistorySourceLinks.class.getName(), VillageHistoryAuditSnapshot.class.getName(),
                        CulturalHeritageSourceLinks.class.getName(), CulturalHeritageAuditSnapshot.class.getName(),
                        HeritageSiteSourceLinks.class.getName(), HeritageSiteAuditSnapshot.class.getName(),
                        AgriculturalProductAuditSnapshot.class.getName(), VillageAgricultureAuditSnapshot.class.getName(),
                        EconomicActivityAuditSnapshot.class.getName(), CommunityFacilityAuditSnapshot.class.getName(),
                        VillageAuditSnapshot.class.getName(), HeritageVerificationAction.class.getName(),
                        HeritageVerificationAuditSnapshot.class.getName(),
                        VillageSourceLink.class.getName(), VillageVerificationAction.class.getName(),
                        VillageVerificationAuditSnapshot.class.getName(), VillageVerificationSupport.class.getName(),
                        PopulationVerificationAction.class.getName(), PopulationVerificationAuditSnapshot.class.getName()),
                module.getNamedInterfaces().getByName("integration").orElseThrow()
                        .asJavaClasses().map(type -> type.getName()).collect(Collectors.toSet()));
        assertTrue(module.isExposed(CulturalHeritageSourceLinks.class));
        assertTrue(module.isExposed(CulturalHeritageAuditSnapshot.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.service.CulturalHeritageSourceLinksService.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.repository.CulturalHeritageSourceLinkRepository.class));
        assertTrue(module.isExposed(SourceLookup.class));
        assertTrue(module.isExposed(AuditWriter.class));
        assertTrue(module.isExposed(AuditSnapshot.class));
        assertTrue(module.isExposed(AuditAction.class));
        assertTrue(module.isExposed(EventSourceLinks.class));
        assertTrue(module.isExposed(HistoricalEventAuditSnapshot.class));
        assertTrue(module.isExposed(VillageHistorySourceLinks.class));
        assertTrue(module.isExposed(VillageHistoryAuditSnapshot.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.service.VillageHistorySourceLinksService.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.repository.VillageHistorySourceLinkRepository.class));
        assertTrue(module.isExposed(HeritageSiteSourceLinks.class));
        assertTrue(module.isExposed(HeritageSiteAuditSnapshot.class));
        assertTrue(module.isExposed(AgriculturalProductAuditSnapshot.class));
        assertTrue(module.isExposed(VillageAgricultureAuditSnapshot.class));
        assertTrue(module.isExposed(EconomicActivityAuditSnapshot.class));
        assertTrue(module.isExposed(CommunityFacilityAuditSnapshot.class));
        assertTrue(module.isExposed(VillageAuditSnapshot.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.service.HeritageSiteSourceLinksService.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.repository.HeritageSiteSourceLinkRepository.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.service.EventSourceLinksService.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.repository.EventSourceLinkRepository.class));
        assertTrue(module.isExposed(VillageVerificationSupport.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.service.VillageVerificationSupportService.class));
        assertFalse(module.isExposed(com.qaryati.dataquality.repository.VillageExistsRepository.class));
        assertFalse(module.isExposed(SourceLookupService.class));
        assertFalse(module.isExposed(AuditWriterService.class));
    }
}
