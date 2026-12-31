package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.events.FailedLoginLockAppliedEvent
import com.vauthenticator.server.events.FailedLoginLockReleasedEvent
import com.vauthenticator.server.login.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.server.login.failedloginlock.FailedLoginLock
import com.vauthenticator.server.login.failedloginlock.FailedLoginLockConfig
import com.vauthenticator.server.login.failedloginlock.FailedLoginLockRepository
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.RecordingEventsDispatcher
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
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

/** The cases of the identity server's `CheckPasswordTest`: both have to give the same answers. */
@ExtendWith(MockKExtension::class)
class LocalPasswordCheckerTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var passwordEncoder: VAuthenticatorPasswordEncoder

    @MockK
    lateinit var failedLoginLockRepository: FailedLoginLockRepository

    @MockK
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    private val eventsDispatcher = RecordingEventsDispatcher()
    private val clientAppId = ClientAppId(A_CLIENT_APP_ID)
    private val active = anAccount().copy(
        password = A_HASH, accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true
    )

    private lateinit var uut: LocalPasswordChecker

    @BeforeEach
    fun setUp() {
        every { passwordEncoder.encode(any()) } returns A_DUMMY_HASH
        uut = LocalPasswordChecker(
            accountRepository,
            passwordEncoder,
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

    private fun stored(account: Account) {
        every { accountRepository.accountFor(EMAIL) } returns account
        every { passwordEncoder.matches(any(), any()) } returns false
        every { passwordEncoder.matches(A_PASSWORD, A_HASH) } returns true
    }

    private fun check(password: String) = uut.check(EMAIL, password, clientAppId)

    private fun refused(reason: RefusalReason) = PasswordCheck.Refused(reason)

    private fun verifyNothingCounted() {
        verify(exactly = 0) { consecutiveFailedLogins.increment(any(), any()) }
        verify(exactly = 0) { consecutiveFailedLogins.reset(any()) }
    }

    @Test
    fun `the right password of an active account is proven and resets the failures`() {
        stored(active)
        every { consecutiveFailedLogins.reset(EMAIL) } just runs

        assertEquals(PasswordCheck.Proven(active.accountHolder()), check(A_PASSWORD))

        verify(exactly = 1) { consecutiveFailedLogins.reset(EMAIL) }
        verify(exactly = 0) { consecutiveFailedLogins.increment(any(), any()) }
    }

    @Test
    fun `a wrong password is refused and counted once`() {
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
    fun `an expired Failed-Login Lock is lifted, for the client app of the login, then the password decides`() {
        val lockedUntil = NOW.minusSeconds(1)
        stored(active.lockUntil(lockedUntil))
        every { failedLoginLockRepository.releaseIfLockedUntil(EMAIL, lockedUntil) } returns true
        every { consecutiveFailedLogins.reset(EMAIL) } just runs

        assertEquals(PasswordCheck.Proven(active.accountHolder()), check(A_PASSWORD))

        val released = eventsDispatcher.dispatched.single() as FailedLoginLockReleasedEvent
        assertEquals(A_CLIENT_APP_ID, released.clientId)
    }

    @Test
    fun `a Failed-Login Lock that has not expired still refuses`() {
        stored(active.lockUntil(NOW.plusSeconds(1)))

        assertEquals(refused(RefusalReason.LOCKED), check(A_PASSWORD))
    }

    @Test
    fun `the wrong password that reaches the threshold locks the account, for the client app of the login`() {
        stored(active)
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns THRESHOLD
        every { consecutiveFailedLogins.reset(EMAIL) } just runs
        every { failedLoginLockRepository.lockUntilIfUnlocked(EMAIL, NOW.plus(LOCK_DURATION)) } returns true

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_WRONG_PASSWORD))

        val applied = eventsDispatcher.dispatched.single() as FailedLoginLockAppliedEvent
        assertEquals(A_CLIENT_APP_ID, applied.clientId)
    }

    @Test
    fun `the events of a login without a client app carry none`() {
        stored(active)
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } returns THRESHOLD
        every { consecutiveFailedLogins.reset(EMAIL) } just runs
        every { failedLoginLockRepository.lockUntilIfUnlocked(EMAIL, any()) } returns true

        uut.check(EMAIL, A_WRONG_PASSWORD, null)

        assertEquals(ClientAppId.empty().content, eventsDispatcher.dispatched.single().clientId)
    }

    @Test
    fun `an unknown username is refused as bad credentials, after hashing once and counting nothing`() {
        every { accountRepository.accountFor(EMAIL) } returns null
        every { passwordEncoder.matches(any(), any()) } returns true

        assertEquals(refused(RefusalReason.BAD_CREDENTIALS), check(A_PASSWORD))

        verify(exactly = 1) { passwordEncoder.matches(A_PASSWORD, A_DUMMY_HASH) }
        verify(exactly = 1) { passwordEncoder.encode(any()) }
        verifyNothingCounted()
    }

    @Test
    fun `a disabled, an expired and a credentials-expired account are refused with their reason`() {
        mapOf(
            active.copy(enabled = false) to RefusalReason.DISABLED,
            active.copy(accountNonExpired = false) to RefusalReason.ACCOUNT_EXPIRED,
            active.copy(credentialsNonExpired = false) to RefusalReason.CREDENTIALS_EXPIRED
        ).forEach { (account, reason) ->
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

    @Test
    fun `an account refused for its state costs one match too`() {
        stored(active.lock())

        check(A_PASSWORD)

        verify(exactly = 1) { passwordEncoder.matches(A_PASSWORD, A_HASH) }
    }

    @Test
    fun `an account that cannot be read is not an answer`() {
        val failure = IllegalStateException("no database")
        every { accountRepository.accountFor(EMAIL) } throws failure

        val unavailable = assertThrows(IdentityServerUnavailableException::class.java) { check(A_PASSWORD) }

        assertEquals(failure, unavailable.cause)
    }

    @Test
    fun `a failure while counting is not a refusal`() {
        val failure = IllegalStateException("no counter")
        stored(active)
        every { consecutiveFailedLogins.increment(EMAIL, LOCK_DURATION) } throws failure
        every { consecutiveFailedLogins.reset(EMAIL) } throws failure

        assertSame(failure, assertThrows(IllegalStateException::class.java) { check(A_WRONG_PASSWORD) })
        assertSame(failure, assertThrows(IllegalStateException::class.java) { check(A_PASSWORD) })
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `a typed username that is not an account cannot forge log lines`(output: CapturedOutput) {
        val typed = "x\r\nThe user admin@domain.com has done an AuthenticationSuccessEvent event"
        every { accountRepository.accountFor(typed) } returns null
        every { passwordEncoder.matches(any(), any()) } returns false

        uut.check(typed, A_PASSWORD, clientAppId)

        assertTrue(output.out.contains("Account not found for x\\r\\nThe user admin@domain.com"), output.out)
        assertTrue(output.out.lines().none { it.startsWith("The user admin@domain.com") }, output.out)
    }
}
