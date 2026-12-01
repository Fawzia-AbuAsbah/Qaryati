package com.qaryati.heritage;

import com.qaryati.QaryatiApplication;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class HeritageArchitectureTest {
    @Test void heritageProductionCodeUsesOnlyPublicModuleApis() {
        var heritage = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.qaryati.heritage");
        classes().that().resideInAPackage("com.qaryati.heritage..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("com.qaryati.heritage..", "com.qaryati.dataquality.api", "com.qaryati.village.api", "com.qaryati.common.response", "com.fasterxml.jackson.annotation", "java..", "jakarta..", "org..")
                .check(heritage);
    }

    @Test void verifiesModuleBoundariesWithoutApplicationContext() {
        ApplicationModules.of(QaryatiApplication.class).verify();
    }

    @Test void sourceWriteIntegrationHasOnlyTheFourAuditedOwningServiceCallers() {
        var owners = java.util.Map.of(
                "com.qaryati.dataquality.api.VillageHistorySourceLinks", "com.qaryati.heritage.service.VillageHistoricalOverviewService",
                "com.qaryati.dataquality.api.EventSourceLinks", "com.qaryati.heritage.service.HistoricalEventService",
                "com.qaryati.dataquality.api.HeritageSiteSourceLinks", "com.qaryati.heritage.service.HeritageSiteService",
                "com.qaryati.dataquality.api.CulturalHeritageSourceLinks", "com.qaryati.heritage.service.CulturalHeritageCrudService");
        var production = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.qaryati");
        int writes = 0;
        for (var type : production) for (var call : type.getMethodCallsFromSelf()) {
            String owner = owners.get(call.getTargetOwner().getName());
            if (owner != null && (call.getName().startsWith("linkNew") || call.getName().equals("replaceSources"))) {
                org.junit.jupiter.api.Assertions.assertEquals(owner, call.getOriginOwner().getName(), call.getDescription());
                writes++;
            }
        }
        org.junit.jupiter.api.Assertions.assertEquals(8, writes);
    }
}
