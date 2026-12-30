package com.vauthenticator.identity.account.domain

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.holding
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-10-25T10:15:30Z")
private const val ADMIN_CLIENT_APP_ID = "AN_ADMIN_CLIENT_APP_ID"

@ExtendWith(MockKExtension::class)
class UpdateAccountAsAdminTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>

    lateinit var underTest: UpdateAccountAsAdmin
    val anAccount = anAccount()
    val request = AdminAccountApiRequest(
        email = anAccount.email,
        enabled = true,
        accountLocked = true,
        authorities = setOf("A_ROLE"),
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )

    @BeforeEach
    fun setUp() {
        underTest = UpdateAccountAsAdmin(
            accountRepository,
            accountAdministrationFor(notAnAdministrator),
            eventsDispatcher,
            Clock.fixed(NOW, ZoneOffset.UTC)
        )
    }

    @Test
    fun `when we change account data`() {
        val account = anAccount.lock().copy(enabled = true, authorities = setOf("A_ROLE"))
        val written = accountRepository.holding(account.email, anAccount())

        underTest.execute(request, ADMIN_CLIENT_APP_ID)

        assertEquals(listOf(account), written)
    }

    @Test
    fun `a caller that is not an administrator cannot give an account the administrator role`() {
        val written = accountRepository.holding(anAccount.email, anAccount())

        assertThrows(AdministrationRequiredException::class.java) {
            underTest.execute(request.copy(authorities = setOf(Role.adminRole().name)), ADMIN_CLIENT_APP_ID)
        }

        assertEquals(emptyList<Account>(), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }

    @Test
    fun `a caller that is not an administrator cannot manage an administrator account`() {
        val anAdministratorAccount = anAccount.copy(authorities = setOf(Role.adminRole().name))
        val written = accountRepository.holding(anAccount.email, anAdministratorAccount)

        assertThrows(AdministrationRequiredException::class.java) {
            underTest.execute(
                request.copy(enabled = false, accountLocked = false, authorities = anAdministratorAccount.authorities),
                ADMIN_CLIENT_APP_ID
            )
        }

        assertEquals(emptyList<Account>(), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }

    @Test
    fun `when the account is not found`() {
        val written = accountRepository.holding(anAccount.email, null)

        underTest.execute(request.copy(accountLocked = false), ADMIN_CLIENT_APP_ID)

        assertEquals(emptyList<Account>(), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }

    @Test
    fun `when an account under a failed-login lock is saved still locked the lock stays temporary`() {
        val locked = anAccount.lockUntil(NOW.plusSeconds(30))
        val written = accountRepository.holding(locked.email, locked)

        underTest.execute(request, ADMIN_CLIENT_APP_ID)

        assertEquals(listOf(locked.copy(enabled = true, authorities = setOf("A_ROLE"))), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }

    @Test
    fun `when an account under a failed-login lock is unlocked the lock ends and the release is published`() {
        val lockedUntil = NOW.plusSeconds(30)
        val locked = anAccount.lockUntil(lockedUntil)
        val event = slot<VAuthenticatorEvent>()
        val written = accountRepository.holding(locked.email, locked)
        every { eventsDispatcher.dispatch(capture(event)) } just runs

        underTest.execute(request.copy(accountLocked = false), ADMIN_CLIENT_APP_ID)

        assertEquals(listOf(locked.unlock().copy(enabled = true, authorities = setOf("A_ROLE"))), written)
        assertTrue(event.captured is FailedLoginLockReleasedEvent)
        assertEquals(locked.username, event.captured.principal)
        assertEquals(ADMIN_CLIENT_APP_ID, event.captured.clientId)
        assertEquals(NOW, event.captured.timeStamp)
        assertEquals(
            FailedLoginLockRelease(FailedLoginLockReleaseReason.ADMIN_UNLOCK, lockedUntil),
            event.captured.payload
        )
    }

    @Test
    fun `when an account with a lasting lock is unlocked no failed-login lock release is published`() {
        val locked = anAccount.lock()
        val written = accountRepository.holding(locked.email, locked)

        underTest.execute(request.copy(accountLocked = false), ADMIN_CLIENT_APP_ID)

        assertEquals(listOf(locked.unlock().copy(enabled = true, authorities = setOf("A_ROLE"))), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }
}
