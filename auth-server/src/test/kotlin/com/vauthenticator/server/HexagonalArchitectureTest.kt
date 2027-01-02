package com.vauthenticator.server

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

private const val SERVER = "com.vauthenticator.server"

// the other packages (login, oidc, events and so on) plug the server into Spring and have no domain of their own
private val DOMAINS = listOf("account", "keys", "mfa", "oauth2.clientapp", "page", "password", "role", "ticket")

private fun everyDomains(layer: String) = DOMAINS.map { "$SERVER.$it.$layer.." }.toTypedArray()

// each domain is wired by classes in its own root package, config wires what they share
private val wiring = (DOMAINS.map { "$SERVER.$it" } + "$SERVER.config..").toTypedArray()

/** Dependencies point inward: the domains know no technology, and only the wiring knows the adapters. */
class HexagonalArchitectureTest {

    private val mainClasses: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVER)

    @Test
    fun `the domains depend on nothing but the domains, the language, the log and the platform's mechanisms`() {
        classes().that().resideInAnyPackage(*everyDomains("domain"))
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                *everyDomains("domain"),
                "com.vauthenticator.platform.events..",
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
        noClasses().that().resideOutsideOfPackages(*everyDomains("adapter"), *wiring)
            .should().dependOnClassesThat().resideInAnyPackage(*everyDomains("adapter"))
            .check(mainClasses)
    }

    @Test
    fun `the adapters do not depend on the endpoints or the wiring`() {
        noClasses().that().resideInAnyPackage(*everyDomains("adapter"))
            .should().dependOnClassesThat().resideInAnyPackage(
                *everyDomains("api"), *everyDomains("web"), "$SERVER.web..", "$SERVER.management..", *wiring
            )
            .check(mainClasses)
    }

    @Test
    fun `no domain uses another domain's adapter, api or web`() {
        classes().that().resideInAnyPackage(*DOMAINS.map { "$SERVER.$it.." }.toTypedArray())
            .should(useNoOtherDomainsOuterLayer)
            .check(mainClasses)
    }

    private val useNoOtherDomainsOuterLayer =
        object : ArchCondition<JavaClass>("use no other domain's adapter, api or web") {
            override fun check(item: JavaClass, events: ConditionEvents) {
                item.directDependenciesFromSelf
                    .filter { isAnotherDomainsOuterLayer(item.packageName, it.targetClass.packageName) }
                    .forEach { events.add(SimpleConditionEvent.violated(item, it.description)) }
            }
        }

    private fun isAnotherDomainsOuterLayer(origin: String, target: String): Boolean =
        DOMAINS.filterNot { origin.isIn("$SERVER.$it") }.any { other ->
            listOf("adapter", "api", "web").any { target.isIn("$SERVER.$other.$it") }
        }

    private fun String.isIn(parent: String) = this == parent || startsWith("$parent.")
}
