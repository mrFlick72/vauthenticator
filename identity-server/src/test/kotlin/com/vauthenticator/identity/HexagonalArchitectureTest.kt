package com.vauthenticator.identity

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test

private const val SERVER = "com.vauthenticator.identity"
private val DOMAINS = listOf("account", "password", "role", "ticket")

private val domainPackages = DOMAINS.map { "$SERVER.$it.." }.toTypedArray()

// each domain is wired by classes in its own root package, config wires what they share
private val wiring = (DOMAINS.map { "$SERVER.$it" } + "$SERVER.config..").toTypedArray()

/** Dependencies point inward: the domains know no technology, and only the wiring knows the adapters. */
class HexagonalArchitectureTest {

    private val mainClasses: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVER)

    @Test
    fun `the domains depend on nothing but the domains, the language, the log and the platform's events`() {
        classes().that().resideInAPackage("$SERVER.*.domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                "$SERVER.*.domain..",
                "com.vauthenticator.platform.events..",
                "com.vauthenticator.platform.extensions..",
                "java..",
                "kotlin..",
                "org.jetbrains.annotations..",
                "org.slf4j.."
            )
            // Task 2.2 removes it: there is no domain class yet
            .allowEmptyShould(true)
            .check(mainClasses)
    }

    @Test
    fun `only the wiring depends on the adapters`() {
        noClasses().that().resideOutsideOfPackages("$SERVER.*.adapter..", *wiring)
            .should().dependOnClassesThat().resideInAPackage("$SERVER.*.adapter..")
            .check(mainClasses)
    }

    @Test
    fun `the adapters do not depend on the endpoints or the wiring`() {
        noClasses().that().resideInAPackage("$SERVER.*.adapter..")
            .should().dependOnClassesThat().resideInAnyPackage("$SERVER.*.api..", "$SERVER.management..", *wiring)
            // Task 2.2 removes it: there is no adapter yet
            .allowEmptyShould(true)
            .check(mainClasses)
    }

    @Test
    fun `no domain uses another domain's adapter or api`() {
        classes().that().resideInAnyPackage(*domainPackages)
            .should(useNoOtherDomainsAdapterOrApi)
            // Task 2.2 removes it: there is no domain yet
            .allowEmptyShould(true)
            .check(mainClasses)
    }

    private val useNoOtherDomainsAdapterOrApi =
        object : ArchCondition<JavaClass>("use no other domain's adapter or api") {
            override fun check(item: JavaClass, events: ConditionEvents) {
                item.directDependenciesFromSelf
                    .filter { isAnotherDomainsAdapterOrApi(item.packageName, it.targetClass.packageName) }
                    .forEach { events.add(SimpleConditionEvent.violated(item, it.description)) }
            }
        }

    private fun isAnotherDomainsAdapterOrApi(origin: String, target: String): Boolean =
        DOMAINS.filterNot { origin == "$SERVER.$it" || origin.startsWith("$SERVER.$it.") }.any { other ->
            listOf("$SERVER.$other.adapter", "$SERVER.$other.api").any { target == it || target.startsWith("$it.") }
        }
}
