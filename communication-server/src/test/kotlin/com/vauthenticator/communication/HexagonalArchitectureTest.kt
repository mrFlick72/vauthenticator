package com.vauthenticator.communication

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test

private const val SERVER = "com.vauthenticator.communication"

/** Dependencies point inward: the domain knows no technology, and only the wiring knows the adapters. */
class HexagonalArchitectureTest {

    private val mainClasses: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVER)

    @Test
    fun `the domain depends on nothing but itself, the language and the log`() {
        classes().that().resideInAPackage("$SERVER.domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                "$SERVER.domain..",
                "com.vauthenticator.platform.extensions..",
                "java..",
                "kotlin..",
                "org.jetbrains.annotations..",
                "org.slf4j.."
            )
            .check(mainClasses)
    }

    @Test
    fun `only the wiring depends on the adapters`() {
        noClasses().that().resideOutsideOfPackages("$SERVER.adapter..", "$SERVER.config..")
            .should().dependOnClassesThat().resideInAPackage("$SERVER.adapter..")
            .check(mainClasses)
    }

    @Test
    fun `the adapters do not depend on the endpoints or the wiring`() {
        noClasses().that().resideInAPackage("$SERVER.adapter..")
            .should().dependOnClassesThat().resideInAnyPackage("$SERVER.api..", "$SERVER.management..", "$SERVER.config..")
            .check(mainClasses)
    }
}
