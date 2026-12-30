package com.vauthenticator.identity.role

import com.vauthenticator.identity.password.domain.AccountPasswords
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitCallTarget
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The administration rules are checked in the use cases, so nothing at runtime stops a writer that forgets the check:
 * this test does, at build time. Another answer to "is the caller an Administrator" would be a way around them too.
 */
class AdministrationArchitectureTest {

    private val repository = "com.vauthenticator.identity.account.domain.AccountRepository"
    private val passwords = "com.vauthenticator.identity.password.domain.AccountPasswords"
    private val check = "com.vauthenticator.identity.account.domain.AccountAdministration"

    private val mainClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.vauthenticator.identity")

    @Test
    fun `every class that writes accounts checks administration`() {
        assertThat(writersOfAccounts(mainClasses)).describedAs("writers of accounts").isNotEmpty
        assertThat(uncheckedWritersOfAccounts(mainClasses))
            .describedAs("writers of accounts that do not check administration")
            .isEmpty()
    }

    // the rule above would pass as well if it saw no writer of passwords
    @Test
    fun `a writer of passwords that skips the check is caught`() {
        val classes = ClassFileImporter().importClasses(
            UncheckedPasswordChange::class.java,
            UncheckedMandatoryPasswordChange::class.java
        )

        assertThat(uncheckedWritersOfAccounts(classes)).containsExactlyInAnyOrder(
            UncheckedPasswordChange::class.java.name,
            UncheckedMandatoryPasswordChange::class.java.name
        )
    }

    private fun writersOfAccounts(classes: JavaClasses): Set<String> =
        classes.classesCalling {
            (it.owner.isAssignableTo(repository) && it.name in setOf("update", "create")) ||
                (it.owner.isAssignableTo(passwords) && it.name in setOf("change", "completeMandatoryChange"))
        }
            // repository implementations and decorators delegate writes
            .filterNot { it.contains(".adapter.") }
            .toSet()

    private fun uncheckedWritersOfAccounts(classes: JavaClasses): Set<String> =
        writersOfAccounts(classes) - classes.classesCalling { it.owner.name == check }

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
    private fun JavaClasses.classesCalling(target: (CodeUnitCallTarget) -> Boolean): Set<String> =
        this
            .filter { javaClass: JavaClass -> javaClass.methodCallsFromSelf.any { target(it.target) } }
            .map { it.name.substringBefore('$') }
            .toSet()
}

private class UncheckedPasswordChange(private val accountPasswords: AccountPasswords) {
    fun execute() = accountPasswords.change("a user", "a hash")
}

private class UncheckedMandatoryPasswordChange(private val accountPasswords: AccountPasswords) {
    fun execute() = accountPasswords.completeMandatoryChange("a user", "a hash")
}
