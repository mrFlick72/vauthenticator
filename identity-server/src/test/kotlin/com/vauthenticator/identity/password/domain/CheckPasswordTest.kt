package com.vauthenticator.identity.password.domain

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLock
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockAppliedEvent
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockConfig
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockRepository
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-10-25T10:15:30Z")
private val LOCK_DURATION: Duration = Duration.ofMinutes(1)
private const val THRESHOLD = 5L
private const val A_PASSWORD = "A_Passw0rd!"
private const val A_WRONG_PASSWORD = "not the password"
private const val A_HASH = "the stored hash"
private const val A_DUMMY_HASH = "the dummy hash"

@ExtendWith(MockKExtension::class)
class CheckPasswordTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var accountPasswords: AccountPasswords

    @MockK
    lateinit var passwordHasher: PasswordHasher

    @MockK
    lateinit var failedLoginLockRepository: FailedLoginLockRepository

    @MockK
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    @MockK
    lateinit var eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>

    lateinit var uut: CheckPassword

    private val active = anAccount().copy(accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true)

    @BeforeEach
    fun setUp() {
        every { passwordHasher.hash(any()) } returns A_DUMMY_HASH
        uut = CheckPassword(
            accountRepository,
            accountPasswords,
            passwordHasher,
            FailedLoginLock(
                accountRepository,
                failedLoginLockRepository,
                consecutiveFailedLogins,
                eventsDispatcher,
                Clock.fixed(NOW, ZoneOffset.UTC),
                FailedLoginLockConfig(threshold = THRESHOLD, duration = LOCK_DURATION)
            )
        )
    }

    private fun stored(account: Account, hash: String? = A_HASH) {
        every { accountRepository.accountFor(EMAIL) } returns account
        every { accountPasswords.hashOf(EMAIL) } returns hash
        every { passwordHasher.matches(any(), any()) } returns false
        every { passwordHasher.matches(A_PASSWORD, A_HASH) } returns true
    }

    private fun check(password: String) = uut.execute(EMAIL, password, A_CLIENT_APP_ID)

    private fun refused(reason: RefusalReason) = PasswordCheck.Refused(reason)

    private fun verifyNothingCounted() {
        verify(exactly = 0) { consecutiveFailedLogins.increment(any(), any()) }
        verify(exactly = 0) { consecutiveFailedLogins.reset(any()) }
    }

    @Test
    fun `the right password of an active account is proven and resets the failures`() {
        stored(active)
        every { consecutiveFailedLogins.reset(EMAIL) } just runs

        assertEquals(PasswordCheck.Proven(active), check(A_PASSWORD))

        verify { consecutiveFailedLogins.reset(EMAIL) }
        verify(exactly = 0) { consecutiveFailedLogins.increment(any(), any()) }
    }

    @Test
    fun `a wrong password is refused and counted`() {
        stored(active)
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns 1

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_WRONG_PASSWORD))

        verify(exactly = 1) { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) }
        verify(exactly = 0) { consecutiveFailedLogins.reset(any()) }
    }

    @Test
    fun `a locked account is refused, even with the right password, without counting`() {
        stored(active.lock())

        assertEquals(refused(RefusalReason.LOCKED), check(A_PASSWORD))
        assertEquals(refused(RefusalReason.LOCKED), check(A_WRONG_PASSWORD))

        verifyNothingCounted()
    }

    @Test
    fun `an expired Failed-Login Lock is lifted, then the password decides`() {
        val lockedUntil = NOW.minusSeconds(1)
        stored(active.lockUntil(lockedUntil))
        every { failedLoginLockRepository.releaseIfLockedUntil(EMAIL, lockedUntil) } returns true
        every { consecutiveFailedLogins.reset(EMAIL) } just runs
        every { eventsDispatcher.dispatch(any()) } just runs

        assertEquals(PasswordCheck.Proven(active.unlock()), check(A_PASSWORD))

        verify { failedLoginLockRepository.releaseIfLockedUntil(EMAIL, lockedUntil) }
    }

    @Test
    fun `the wrong password that reaches the threshold locks the account and publishes the lock`() {
        stored(active)
        val event = slot<VAuthenticatorEvent>()
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns THRESHOLD
        every { consecutiveFailedLogins.reset(EMAIL) } just runs
        every { failedLoginLockRepository.lockUntilIfUnlocked(EMAIL, NOW.plus(LOCK_DURATION)) } returns true
        every { eventsDispatcher.dispatch(capture(event)) } just runs

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_WRONG_PASSWORD))

        assertEquals(FailedLoginLockAppliedEvent::class.java, event.captured.javaClass)
        assertEquals(A_CLIENT_APP_ID, event.captured.clientId)
    }

    @Test
    fun `a failed login that cannot be counted is an error, not a refusal`() {
        stored(active)
        val redisIsDown = IllegalStateException("the count cannot be written")
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } throws redisIsDown

        assertSame(redisIsDown, assertThrows<IllegalStateException> { check(A_WRONG_PASSWORD) })
    }

    @Test
    fun `the events of a check without a client app carry none`() {
        stored(active)
        val event = slot<VAuthenticatorEvent>()
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns THRESHOLD
        every { consecutiveFailedLogins.reset(EMAIL) } just runs
        every { failedLoginLockRepository.lockUntilIfUnlocked(EMAIL, any()) } returns true
        every { eventsDispatcher.dispatch(capture(event)) } just runs

        uut.execute(EMAIL, A_WRONG_PASSWORD, null)

        assertEquals("", event.captured.clientId)
    }

    @Test
    fun `an unknown username is refused as bad credentials, after hashing once and counting nothing`() {
        every { accountRepository.accountFor(EMAIL) } returns null
        every { passwordHasher.matches(any(), any()) } returns true

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_PASSWORD))
        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_WRONG_PASSWORD))

        verify(exactly = 1) { passwordHasher.matches(A_PASSWORD, A_DUMMY_HASH) }
        verify(exactly = 1) { passwordHasher.matches(A_WRONG_PASSWORD, A_DUMMY_HASH) }
        // the dummy hash is made with the hasher once, not at every check
        verify(exactly = 1) { passwordHasher.hash(any()) }
        verifyNothingCounted()
    }

    @Test
    fun `an account without a stored hash is refused as bad credentials, after hashing once`() {
        stored(active, hash = null)
        every { passwordHasher.matches(A_PASSWORD, A_DUMMY_HASH) } returns true
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns 1

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_PASSWORD))

        verify(exactly = 1) { passwordHasher.matches(any(), any()) }
    }

    @Test
    fun `a disabled, an expired and a credentials-expired account are refused with their reason`() {
        val refusals = mapOf(
            active.copy(enabled = false) to RefusalReason.DISABLED,
            active.copy(accountNonExpired = false) to RefusalReason.ACCOUNT_EXPIRED,
            active.copy(credentialsNonExpired = false) to RefusalReason.CREDENTIALS_EXPIRED
        )

        refusals.forEach { (account, reason) ->
            stored(account)

            assertEquals(refused(reason), check(A_PASSWORD))
        }

        verifyNothingCounted()
    }

    @Test
    fun `the state of the account is told in the order Spring Security checks it`() {
        val everything = active.lock().copy(enabled = false, accountNonExpired = false, credentialsNonExpired = false)
        stored(everything)
        assertEquals(refused(RefusalReason.LOCKED), check(A_WRONG_PASSWORD))

        stored(everything.unlock())
        assertEquals(refused(RefusalReason.DISABLED), check(A_WRONG_PASSWORD))

        stored(everything.unlock().copy(enabled = true))
        assertEquals(refused(RefusalReason.ACCOUNT_EXPIRED), check(A_WRONG_PASSWORD))

        stored(active.copy(credentialsNonExpired = false))
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns 1
        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_WRONG_PASSWORD))
    }

    // or how long the answer takes would tell which accounts are locked, disabled or expired
    @Test
    fun `an account refused for its state costs one match too`() {
        stored(active.lock())

        check(A_PASSWORD)

        verify(exactly = 1) { passwordHasher.matches(A_PASSWORD, A_HASH) }
    }
}
