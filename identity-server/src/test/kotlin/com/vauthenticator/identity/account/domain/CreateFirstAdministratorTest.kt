package com.vauthenticator.identity.account.domain

import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.account.domain.signup.SignedUpAccount
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.anAdministrator
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.aPasswordHasher
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CreateFirstAdministratorTest {

    private val now = Instant.parse("2026-12-31T10:00:00Z")
    private val adminAccount = AdminAccount(
        email = "ops@acme.io",
        password = "S3cret!x",
        firstName = "Ops",
        lastName = "Team",
        birthDate = Date.isoDateFor("1990-12-11"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = UserLocale.localeFrom("it-IT")
    )
    private val roleRepository = mockk<RoleRepository> { every { save(any()) } just runs }
    private val passwordPolicy = mockk<PasswordPolicy> { every { accept(any(), any()) } just runs }
    private val passwordHistoryRepository =
        mockk<PasswordHistoryRepository> { every { store(any(), any()) } just runs }
    private val created = slot<Account>()
    private val accountRepository =
        mockk<AccountRepository> { every { create(capture(created), any()) } just runs }
    private val events = RecordingEventsDispatcher()

    private fun uut(caller: Administration = anAdministrator) = CreateFirstAdministrator(
        adminAccount,
        roleRepository,
        passwordPolicy,
        aPasswordHasher,
        passwordHistoryRepository,
        accountRepository,
        accountAdministrationFor(caller),
        events,
        Clock.fixed(now, ZoneOffset.UTC)
    )

    @Test
    fun `the administrator is the one given, with both default roles, enabled, unlocked and verified`() {
        uut().execute()

        assertEquals(
            Account(
                accountNonExpired = true,
                accountNonLocked = true,
                credentialsNonExpired = true,
                enabled = true,
                username = "ops@acme.io",
                authorities = setOf("ROLE_USER", "VAUTHENTICATOR_ADMIN"),
                groups = emptySet(),
                email = "ops@acme.io",
                emailVerified = true,
                firstName = "Ops",
                lastName = "Team",
                birthDate = adminAccount.birthDate,
                phone = adminAccount.phone,
                locale = adminAccount.locale,
                mandatoryAction = AccountMandatoryAction.NO_ACTION
            ),
            created.captured
        )
    }

    @Test
    fun `the roles are saved before the account, which keeps the hash in the history too`() {
        uut().execute()

        verifyOrder {
            roleRepository.save(Role("ROLE_USER", "Generic user role"))
            roleRepository.save(Role("VAUTHENTICATOR_ADMIN", "VAuthenticator admin role"))
            passwordPolicy.accept("ops@acme.io", "S3cret!x")
            accountRepository.create(any(), "hash-of-S3cret!x")
            passwordHistoryRepository.store("ops@acme.io", Password("hash-of-S3cret!x"))
        }
    }

    @Test
    fun `the sign-up is published for the admin client app`() {
        uut().execute()

        val event = events.dispatched.single() as SignUpEvent
        assertEquals("ops@acme.io", event.principal)
        assertEquals("admin", event.clientId)
        assertEquals(now, event.timeStamp)
        assertEquals(SignedUpAccount(created.captured.profile()), event.payload)
    }

    @Test
    fun `a password the policy refuses creates no account`() {
        every { passwordPolicy.accept(any(), any()) } throws PasswordPolicyViolation("refused")

        assertThrows(PasswordPolicyViolation::class.java) { uut().execute() }

        verify(exactly = 0) { accountRepository.create(any(), any()) }
        verify(exactly = 0) { passwordHistoryRepository.store(any(), any()) }
        assertTrue(events.dispatched.isEmpty())
    }

    @Test
    fun `it checks administration before it writes the account`() {
        assertThrows(AdministrationRequiredException::class.java) { uut(notAnAdministrator).execute() }

        verify(exactly = 0) { accountRepository.create(any(), any()) }
    }

    @Test
    fun `the password is never in its text`() {
        assertEquals("AdminAccount(*****)", adminAccount.toString())
    }
}
