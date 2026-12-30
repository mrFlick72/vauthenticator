package com.vauthenticator.identity.password.domain.changepassword

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.aPasswordHasher
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ChangePasswordTest {

    private val now = Instant.parse("2026-12-30T10:00:00Z")
    private val passwordPolicy = mockk<PasswordPolicy> { every { accept(any(), any()) } just runs }
    private val accountRepository = mockk<AccountRepository> { every { accountFor(EMAIL) } returns anAccount() }
    private val accountPasswords = mockk<AccountPasswords> { every { change(any(), any()) } just runs }
    private val history = mockk<PasswordHistoryRepository> { every { store(any(), any()) } just runs }
    private val events = RecordingEventsDispatcher()

    private val uut = ChangePassword(
        passwordPolicy,
        aPasswordHasher,
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        accountPasswords,
        history,
        events,
        Clock.fixed(now, ZoneOffset.UTC)
    )

    @Test
    fun `the password changes, goes in the history and is published`() {
        uut.execute(EMAIL, "a new password")

        verifyOrder {
            passwordPolicy.accept(EMAIL, "a new password")
            accountPasswords.change(EMAIL, "hash-of-a new password")
            history.store(EMAIL, Password("hash-of-a new password"))
        }
        val event = events.dispatched.single() as ChangePasswordEvent
        assertEquals(EMAIL, event.principal)
        assertEquals(now, event.timeStamp)
        assertEquals(PasswordWasChanged, event.payload)
    }

    @Test
    fun `an unknown account is an error`() {
        every { accountRepository.accountFor(EMAIL) } returns null

        assertThrows(AccountNotFoundException::class.java) { uut.execute(EMAIL, "a new password") }

        verify { accountPasswords wasNot io.mockk.Called }
        assertTrue(events.dispatched.isEmpty())
    }

    @Test
    fun `a refused password changes nothing`() {
        every { passwordPolicy.accept(EMAIL, "weak") } throws PasswordPolicyViolation("too short")

        assertThrows(PasswordPolicyViolation::class.java) { uut.execute(EMAIL, "weak") }

        verify { accountPasswords wasNot io.mockk.Called }
        verify { history wasNot io.mockk.Called }
        assertTrue(events.dispatched.isEmpty())
    }
}
