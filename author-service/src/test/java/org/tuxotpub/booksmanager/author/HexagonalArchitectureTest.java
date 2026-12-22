package org.tuxotpub.booksmanager.author;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces the hexagonal dependency rule (see CLAUDE.md, "Architecture"). Mirrored by
 * publication-service's {@code HexagonalArchitectureTest.kt}.
 */
@AnalyzeClasses(
    packages = "org.tuxotpub.booksmanager.author",
    importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

  /**
   * Dependencies point inwards (adapters → ports → domain) and adapters never depend on each other.
   * {@code config} is the composition root and may wire anything. {@code adapter.mapping} (shared
   * MapStruct annotations) belongs to no layer.
   */
  @ArchTest
  static final ArchRule adaptersDependOnlyInwards =
      onionArchitecture()
          .domainModels("..author.domain..")
          .domainServices("..author.application.port..")
          .applicationServices("..author.application.service..")
          .adapter("inbound web", "..author.adapter.inbound.web..")
          .adapter("inbound messaging", "..author.adapter.inbound.messaging..")
          .adapter("outbound persistence", "..author.adapter.outbound.persistence..")
          .adapter("outbound messaging", "..author.adapter.outbound.messaging..")
          .ignoreDependency(resideInAPackage("..author.config.."), alwaysTrue());

  /**
   * Adapters reach the application through its ports, never through the service implementations.
   */
  @ArchTest
  static final ArchRule adaptersUseOnlyPorts =
      noClasses()
          .that()
          .resideInAPackage("..author.adapter..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..author.application.service..");

  /** Ports are interfaces. */
  @ArchTest
  static final ArchRule portsAreInterfaces =
      classes()
          .that()
          .resideInAPackage("..author.application.port..")
          .and()
          .areTopLevelClasses()
          .should()
          .beInterfaces();

  /** The domain imports nothing but the JDK. */
  @ArchTest
  static final ArchRule domainDependsOnlyOnJdk =
      classes()
          .that()
          .resideInAPackage("..author.domain..")
          .should()
          .onlyDependOnClassesThat()
          .resideInAnyPackage("..author.domain..", "java..");

  /**
   * The application depends on the domain and common's paging; Spring's @Service/@Transactional are
   * the exception.
   */
  @ArchTest
  static final ArchRule applicationDependsOnlyOnDomain =
      classes()
          .that()
          .resideInAPackage("..author.application..")
          .should()
          .onlyDependOnClassesThat()
          .resideInAnyPackage(
              "..author.application..",
              "..author.domain..",
              "org.tuxotpub.booksmanager.common.paging..",
              "org.springframework.stereotype..",
              "org.springframework.transaction.annotation..",
              "org.slf4j..",
              "lombok..",
              "java..");
}
