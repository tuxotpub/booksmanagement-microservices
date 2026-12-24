package org.tuxotpub.booksmanager.publication

import com.tngtech.archunit.base.DescribedPredicate.alwaysTrue
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.onionArchitecture

/**
 * Enforces the hexagonal dependency rule (see CLAUDE.md, "Architecture"). Mirrors author-service's
 * `HexagonalArchitectureTest.java`. ArchUnit reads bytecode, so the Kotlin runtime (`kotlin..`,
 * `org.jetbrains.annotations..`) is allowed where the Java service allows only the JDK and Lombok.
 */
@AnalyzeClasses(
    packages = ["org.tuxotpub.booksmanager.publication"],
    importOptions = [ImportOption.DoNotIncludeTests::class]
)
class HexagonalArchitectureTest {
    companion object {
        /**
         * Dependencies point inwards (adapters → ports → domain) and adapters never depend on each other. `config` is
         * the composition root and may wire anything.
         */
        @JvmField
        @ArchTest
        val adaptersDependOnlyInwards: ArchRule = onionArchitecture()
            .domainModels("..publication.domain..")
            .domainServices("..publication.application.port..")
            .applicationServices("..publication.application.service..")
            .adapter("inbound web", "..publication.adapter.inbound.web..")
            .adapter("inbound messaging", "..publication.adapter.inbound.messaging..")
            .adapter("outbound persistence", "..publication.adapter.outbound.persistence..")
            .adapter("outbound messaging", "..publication.adapter.outbound.messaging..")
            .ignoreDependency(resideInAPackage("..publication.config.."), alwaysTrue())

        /** Adapters reach the application through its ports, never through the service implementations. */
        @JvmField
        @ArchTest
        val adaptersUseOnlyPorts: ArchRule = noClasses()
            .that().resideInAPackage("..publication.adapter..")
            .should().dependOnClassesThat().resideInAPackage("..publication.application.service..")

        /** Ports are interfaces (top-level only: Kotlin compiles default methods into nested `DefaultImpls` classes). */
        @JvmField
        @ArchTest
        val portsAreInterfaces: ArchRule = classes()
            .that().resideInAPackage("..publication.application.port..")
            .and().areTopLevelClasses()
            .should().beInterfaces()

        /** The domain imports nothing but the JDK (and the Kotlin runtime). */
        @JvmField
        @ArchTest
        val domainDependsOnlyOnJdk: ArchRule = classes()
            .that().resideInAPackage("..publication.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(
                "..publication.domain..",
                "java..",
                "kotlin..",
                "org.jetbrains.annotations.."
            )

        /** The application depends on the domain and common's paging; Spring's @Service/@Transactional are the exception. */
        @JvmField
        @ArchTest
        val applicationDependsOnlyOnDomain: ArchRule = classes()
            .that().resideInAPackage("..publication.application..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(
                "..publication.application..",
                "..publication.domain..",
                "org.tuxotpub.booksmanager.common.paging..",
                "org.springframework.stereotype..",
                "org.springframework.transaction.annotation..",
                "org.slf4j..",
                "java..",
                "kotlin..",
                "org.jetbrains.annotations.."
            )
    }
}
