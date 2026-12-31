package com.vauthenticator.identity.role

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.AccessTarget
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.function.BiConsumer

/**
 * The administration rules are checked in the use cases, so nothing at runtime stops a writer that forgets the check:
 * this test does, at build time. Another answer to "is the caller an Administrator" would be a way around them too.
 */
class AdministrationArchitectureTest {

    private val repository = "com.vauthenticator.identity.account.domain.AccountRepository"
    private val passwords = "com.vauthenticator.identity.password.domain.AccountPasswords"
    private val lifeCycleRules = "com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository"
    private val check = "com.vauthenticator.identity.account.domain.AccountAdministration"

    // the job has no caller to check: it only removes the rules of accounts that no longer exist
    private val lifeCycleJob = "com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules"

    // all the others write, so that a new method is covered by itself
    private val passwordReads = setOf("hashOf")

    // the finds read, and the job alone advances a rule
    private fun isLifeCycleRead(method: String) = method.startsWith("find") || method == "updateLastEvaluationDate"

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
        writers(classes) {
            (it.owner.isAssignableTo(repository) && it.name in setOf("update", "create")) ||
                (it.owner.isAssignableTo(passwords) && it.name !in passwordReads)
        }

    private fun uncheckedWritersOfAccounts(classes: JavaClasses): Set<String> =
        writersOfAccounts(classes) - checkers(classes)

    private fun writersOfLifeCycleRules(classes: JavaClasses): Set<String> =
        writers(classes) { it.owner.isAssignableTo(lifeCycleRules) && !isLifeCycleRead(it.name) } -
            lifeCycleJob

    private fun uncheckedWritersOfLifeCycleRules(classes: JavaClasses): Set<String> =
        writersOfLifeCycleRules(classes) - checkers(classes)

    // repository implementations and decorators delegate writes
    private fun writers(classes: JavaClasses, write: (AccessTarget) -> Boolean): Set<String> =
        classes.classesUsing(write).filterNot { it.contains(".adapter.") }.toSet()

    private fun checkers(classes: JavaClasses): Set<String> = classes.classesUsing { it.owner.name == check }

    @Test
    fun `a writer that passes a write as a method reference is caught`() {
        assertThat(uncheckedWritersOfAccounts(importedWithNested(UncheckedReferencedPasswordChange::class.java)))
            .containsExactly(UncheckedReferencedPasswordChange::class.java.name)
    }

    // a Java functional interface gets the method itself, without a call in any class
    @Test
    fun `a writer that passes a write as a Java functional interface is caught`() {
        assertThat(uncheckedWritersOfAccounts(importedWithNested(UncheckedPasswordChangeForJava::class.java)))
            .containsExactly(UncheckedPasswordChangeForJava::class.java.name)
    }

    @Test
    fun `a writer using a method added to the passwords later is caught`() {
        assertThat(uncheckedWritersOfAccounts(importedWithNested(UncheckedNewPasswordWrite::class.java)))
            .containsExactly(UncheckedNewPasswordWrite::class.java.name)
    }

    @Test
    fun `reading a password hash is not a write`() {
        assertThat(writersOfAccounts(importedWithNested(PasswordReader::class.java))).isEmpty()
    }

    // the compiler may put what a class does in classes nested in it
    private fun importedWithNested(type: Class<*>): JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.OnlyIncludeTests())
            .importPackagesOf(type)
            .that(DescribedPredicate.describe("${type.simpleName} and its nested classes") {
                it.name.substringBefore('$') == type.name
            })

    @Test
    fun `every class that writes password lifecycle rules checks who may manage the account`() {
        assertThat(writersOfLifeCycleRules(mainClasses)).describedAs("writers of lifecycle rules").isNotEmpty
        assertThat(uncheckedWritersOfLifeCycleRules(mainClasses))
            .describedAs("writers of lifecycle rules that do not check administration")
            .isEmpty()
    }

    @Test
    fun `a writer of password lifecycle rules that skips the check is caught`() {
        val classes = importedWithNested(UncheckedLifeCycleRuleWrite::class.java)

        assertThat(uncheckedWritersOfLifeCycleRules(classes))
            .containsExactly(UncheckedLifeCycleRuleWrite::class.java.name)
    }

    @Test
    fun `a writer using a method added to the lifecycle repository later is caught`() {
        assertThat(uncheckedWritersOfLifeCycleRules(importedWithNested(UncheckedNewLifeCycleRuleWrite::class.java)))
            .containsExactly(UncheckedNewLifeCycleRuleWrite::class.java.name)
    }

    @Test
    fun `only the security context and tenant setup decide who is an administrator`() {
        val implementations = mainClasses
            .filter { it.isAssignableTo("com.vauthenticator.identity.role.domain.Administration") && !it.isInterface }
            .map { it.name }

        assertThat(implementations).containsExactlyInAnyOrder(
            "com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration",
            "com.vauthenticator.identity.management.TenantSetUpAdministration"
        )
    }

    // calls and method references: a reference turned into a Java functional interface leaves no call.
    // A lambda or a nested class belongs to the class it is written in
    private fun JavaClasses.classesUsing(target: (AccessTarget) -> Boolean): Set<String> =
        this
            .filter { javaClass: JavaClass ->
                (javaClass.methodCallsFromSelf + javaClass.methodReferencesFromSelf).any { target(it.target) }
            }
            .map { it.name.substringBefore('$') }
            .toSet()
}

private class UncheckedPasswordChange(private val accountPasswords: AccountPasswords) {
    fun execute() = accountPasswords.change("a user", "a hash")
}

private class UncheckedMandatoryPasswordChange(private val accountPasswords: AccountPasswords) {
    fun execute() = accountPasswords.completeMandatoryChange("a user", "a hash")
}

private class UncheckedReferencedPasswordChange(private val accountPasswords: AccountPasswords) {
    fun execute() = listOf("a user" to "a hash").forEach { apply(accountPasswords::change, it) }

    private fun apply(write: (String, String) -> Unit, password: Pair<String, String>) =
        write(password.first, password.second)
}

private interface ExtendedAccountPasswords : AccountPasswords {
    fun expire(username: String)
}

private class UncheckedNewPasswordWrite(private val accountPasswords: ExtendedAccountPasswords) {
    fun execute() = accountPasswords.expire("a user")
}

private class PasswordReader(private val accountPasswords: AccountPasswords) {
    fun execute() = accountPasswords.hashOf("a user")
}

private class UncheckedPasswordChangeForJava(private val accountPasswords: AccountPasswords) {
    fun execute() = mapOf("a user" to "a hash").forEach(BiConsumer(accountPasswords::change))
}

private class UncheckedLifeCycleRuleWrite(private val repository: PasswordLifeCycleRepository) {
    fun execute() = repository.delete("a user", PasswordLifeCycleAction.ACCOUNT_LOCK)
}

private interface ExtendedPasswordLifeCycleRepository : PasswordLifeCycleRepository {
    fun expireAll()
}

private class UncheckedNewLifeCycleRuleWrite(private val repository: ExtendedPasswordLifeCycleRepository) {
    fun execute() = repository.expireAll()
}
