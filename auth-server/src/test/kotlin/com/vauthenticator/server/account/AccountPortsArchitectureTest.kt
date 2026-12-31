package com.vauthenticator.server.account

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SERVER = "com.vauthenticator.server"

/**
 * This server asks about accounts through `AccountHolders`, `PasswordChecker` and `AccountFlows` (root ADR 0006): what
 * answers them can move to another server without touching who asks.
 */
class AccountPortsArchitectureTest {

    private val mainClasses: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVER)

    // what leaves for the identity server as a whole, wiring included, and so still reads its own tables
    private val movingOut = listOf(
        "$SERVER.account.",
        "$SERVER.password.",
        "$SERVER.management.",
        "$SERVER.login.failedloginlock."
    )

    // Task 7.2 switches it to AccountFlows and removes this exclusion
    private val notSwitchedYet = setOf("$SERVER.password.web.ChangePasswordController")

    @Test
    fun `only the local adapter uses the account repository`() {
        val users = usersOf("$SERVER.account.domain.AccountRepository")

        assertThat(users).contains("$SERVER.account.adapter.local.LocalAccountHolders")
        assertThat(users.filterNot { mayUseTheRepository(it) } - notSwitchedYet).isEmpty()
    }

    @Test
    fun `only the local adapter counts the failed logins`() {
        val users = usersOf("$SERVER.login.failedloginlock.FailedLoginLock")
            .filterNot { it.startsWith("$SERVER.login.failedloginlock.") }

        assertThat(users).isNotEmpty().allMatch { it.startsWith("$SERVER.account.adapter.local.") }
    }

    // in those packages too, the pages and the login workflow stay here
    private fun mayUseTheRepository(className: String) =
        movingOut.any { className.startsWith(it) } && !className.contains(".web.") &&
                !className.endsWith("LoginWorkflowHandler")

    // a lambda or a nested class belongs to the class it is written in
    private fun usersOf(used: String): Set<String> =
        mainClasses
            .filter { javaClass -> javaClass.directDependenciesFromSelf.any { it.targetClass.name == used } }
            .map { it.name.substringBefore('$') }
            .toSet() - used
}
