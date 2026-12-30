package com.vauthenticator.identity.account.domain.signup

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class SignUpTest {

    private val now = Instant.parse("2026-12-30T10:00:00Z")
    private val passwordPolicy = mockk<PasswordPolicy> { every { accept(any(), any()) } just runs }
    private val passwordHistoryRepository =
        mockk<PasswordHistoryRepository> { every { store(any(), any()) } just runs }
    private val created = slot<Account>()
    private val accountRepository =
        mockk<AccountRepository> { every { create(capture(created), any()) } just runs }
    private val events = RecordingEventsDispatcher()

    private val uut = SignUp(
        passwordPolicy,
        aPasswordHasher,
        passwordHistoryRepository,
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        events,
        Clock.fixed(now, ZoneOffset.UTC)
    )

    private val newAccount = NewAccount(
        email = EMAIL,
        password = "a secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = null,
        phone = null,
        locale = null
    )

    @Test
    fun `a new account has the default role only, no group, and is locked until verified`() {
        uut.execute(A_CLIENT_APP_ID, newAccount)

        assertEquals(
            Account(
                accountNonExpired = true,
                accountNonLocked = false,
                credentialsNonExpired = true,
                enabled = false,
                username = EMAIL,
                authorities = setOf("ROLE_USER"),
                groups = emptySet(),
                email = EMAIL,
                emailVerified = false,
                firstName = "A First Name",
                lastName = "A Last Name",
                birthDate = null,
                phone = null,
                locale = null,
                mandatoryAction = AccountMandatoryAction.NO_ACTION
            ),
            created.captured
        )
    }

    @Test
    fun `the password is stored hashed, in the history too, before the event`() {
        uut.execute(A_CLIENT_APP_ID, newAccount)

        verifyOrder {
            passwordPolicy.accept(EMAIL, "a secret")
            accountRepository.create(any(), "hash-of-a secret")
            passwordHistoryRepository.store(EMAIL, Password("hash-of-a secret"))
        }
    }

    @Test
    fun `the event has the profile of the new account and no password`() {
        uut.execute(A_CLIENT_APP_ID, newAccount)

        val event = events.dispatched.single() as SignUpEvent
        assertEquals(EMAIL, event.principal)
        assertEquals(A_CLIENT_APP_ID, event.clientId)
        assertEquals(now, event.timeStamp)
        assertEquals(SignedUpAccount(created.captured.profile()), event.payload)
    }

    @Test
    fun `a refused password creates nothing`() {
        every { passwordPolicy.accept(EMAIL, "a secret") } throws PasswordPolicyViolation("too short")

        assertThrows(PasswordPolicyViolation::class.java) { uut.execute(A_CLIENT_APP_ID, newAccount) }

        verify(exactly = 0) { accountRepository.create(any(), any()) }
        assertTrue(events.dispatched.isEmpty())
    }

    @Test
    fun `an account that exists already leaves no history and no event`() {
        every { accountRepository.create(any(), any()) } throws AccountRegistrationException("exists")

        assertThrows(AccountRegistrationException::class.java) { uut.execute(A_CLIENT_APP_ID, newAccount) }

        verify(exactly = 0) { passwordHistoryRepository.store(any(), any()) }
        assertTrue(events.dispatched.isEmpty())
    }

    @Test
    fun `a new account does not show its password`() {
        assertFalse(newAccount.toString().contains("a secret"))
    }
}
