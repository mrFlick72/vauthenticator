package com.vauthenticator.server.role

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The administration rules (ADR 0017, ADR 0018) are checked in the use cases, so nothing at runtime stops a writer
 * that forgets the check: this test does, at build time.
 */
class AdministrationArchitectureTest {

    private val mainClasses: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.vauthenticator.server")

    @Test
    fun `every class that writes accounts checks administration`() {
        assertEveryWriterChecks(
            repository = "com.vauthenticator.server.account.domain.AccountRepository",
            writes = setOf("save", "create"),
            check = "com.vauthenticator.server.account.domain.AccountAdministration"
        )
    }

    @Test
    fun `every class that writes client applications checks administration, each write with its own check`() {
        // only checkSave looks at the scopes the client app is about to have
        mapOf("save" to "checkSave", "delete" to "checkDelete").forEach { (write, checkMethod) ->
            assertEveryWriterChecks(
                repository = "com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository",
                writes = setOf(write),
                check = "com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationAdministration",
                checkMethod = checkMethod
            )
        }
    }

    @Test
    fun `every class that writes password lifecycle rules checks who may manage the account`() {
        assertEveryWriterChecks(
            repository = "com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleRepository",
            writes = setOf("store", "delete"),
            check = "com.vauthenticator.server.account.domain.AccountAdministration",
            // the job only removes the rules of accounts that no longer exist
            alsoExempt = setOf("com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleExecutorJob")
        )
    }

    @Test
    fun `only the security context and tenant setup decide who is an administrator`() {
        val implementations = mainClasses
            .filter { it.isAssignableTo("com.vauthenticator.server.role.domain.Administration") && !it.isInterface }
            .map { it.name }

        assertThat(implementations).containsExactlyInAnyOrder(
            "com.vauthenticator.server.role.adapter.security.SecurityContextAdministration",
            "com.vauthenticator.server.management.TenantSetUpAdministration"
        )
    }

    private fun assertEveryWriterChecks(
        repository: String,
        writes: Set<String>,
        check: String,
        checkMethod: String? = null,
        alsoExempt: Set<String> = emptySet()
    ) {
        val writers = classesCalling { it.owner.isAssignableTo(repository) && it.name in writes }
            .filterNot { isExempt(it) || it in alsoExempt }
        val checkers = classesCalling { it.owner.name == check && (checkMethod == null || it.name == checkMethod) }

        assertThat(writers).describedAs("callers of $writes of $repository").isNotEmpty
        assertThat(writers - checkers)
            .describedAs("callers of $writes of $repository that do not call ${listOfNotNull(check, checkMethod).joinToString(".")}")
            .isEmpty()
    }

    // a lambda or a nested class belongs to the class it is written in
    private fun classesCalling(target: (com.tngtech.archunit.core.domain.AccessTarget.CodeUnitCallTarget) -> Boolean) =
        mainClasses
            .filter { javaClass -> javaClass.methodCallsFromSelf.any { target(it.target) } }
            .map { topLevelNameOf(it) }
            .toSet()

    private fun topLevelNameOf(javaClass: JavaClass) = javaClass.name.substringBefore('$')

    // repository implementations and decorators delegate writes
    private fun isExempt(className: String) = className.contains(".adapter.")
}
