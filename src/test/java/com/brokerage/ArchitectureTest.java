package com.brokerage;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.data.repository.Repository;

@AnalyzeClasses(packages = "com.brokerage", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule layersPointInward = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("API").definedBy("com.brokerage..api..")
            .layer("Application").definedBy("com.brokerage..application..")
            .layer("Domain").definedBy("com.brokerage..domain..")
            .layer("Infrastructure").definedBy("com.brokerage..infrastructure..")
            .whereLayer("API").mayNotBeAccessedByAnyLayer()
            .whereLayer("Application").mayOnlyBeAccessedByLayers("API")
            .whereLayer("Infrastructure").mayOnlyBeAccessedByLayers("Application")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("API", "Application", "Infrastructure");

    @ArchTest
    static final ArchRule domainIsFrameworkFree = noClasses()
            .that().resideInAPackage("com.brokerage..domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "com.brokerage..api..", "com.brokerage.security..")
            .because("business rules must be testable without Spring (JPA annotations are accepted, ADR-0001)");

    @ArchTest
    static final ArchRule featuresHaveNoCycles = slices()
            .matching("com.brokerage.(*)..")
            .should().beFreeOfCycles()
            .because("features depend in one direction: order -> asset -> customer");

    @ArchTest
    static final ArchRule repositoriesLiveInInfrastructure = classes()
            .that().areAssignableTo(Repository.class)
            .should().resideInAPackage("com.brokerage..infrastructure..");
}
