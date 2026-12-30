package com.vauthenticator.identity.role

import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitCallTarget
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The administration rules are checked in the use cases, so nothing at runtime stops a writer that forgets the check:
 * this test does, at build time. Another answer to "is the caller an Administrator" would be a way around them too.
 */
class AdministrationArchitectureTest {

    private val mainClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.vauthenticator.identity")

    @Test
    fun `every class that writes accounts checks administration`() {
        val repository = "com.vauthenticator.identity.account.domain.AccountRepository"
        val check = "com.vauthenticator.identity.account.domain.AccountAdministration"
        // repository implementations and decorators delegate writes
        val writers = classesCalling { it.owner.isAssignableTo(repository) && it.name in setOf("update", "create") }
            .filterNot { it.contains(".adapter.") }
        val checkers = classesCalling { it.owner.name == check }

        assertThat(writers).describedAs("writers of $repository").isNotEmpty
        assertThat(writers - checkers.toSet()).describedAs("writers of $repository that do not call $check").isEmpty()
    }

    @Test
    fun `only the security context decides who is an administrator`() {
        val implementations = mainClasses
            .filter { it.isAssignableTo("com.vauthenticator.identity.role.domain.Administration") && !it.isInterface }
            .map { it.name }

        assertThat(implementations).containsExactly(
            "com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration"
        )
    }

    // a lambda or a nested class belongs to the class it is written in
    private fun classesCalling(target: (CodeUnitCallTarget) -> Boolean): Set<String> =
        mainClasses
            .filter { javaClass: JavaClass -> javaClass.methodCallsFromSelf.any { target(it.target) } }
            .map { it.name.substringBefore('$') }
            .toSet()
}
