package com.vauthenticator.identity.password.domain.failedloginlock

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.FailedLoginLockRelease
import com.vauthenticator.identity.account.domain.FailedLoginLockReleaseReason
import com.vauthenticator.identity.account.domain.FailedLoginLockReleasedEvent
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock
import java.time.Duration
import java.time.temporal.ChronoUnit

/** A [threshold] of 0 or less switches the Failed-Login Lock off. */
data class FailedLoginLockConfig(val threshold: Long, val duration: Duration)

/**
 * The Failed-Login Lock of the accounts. [accountRepository] has to read the database, never a cache: the answer
 * depends on the lock as it is now.
 */
class FailedLoginLock(
    private val accountRepository: AccountRepository,
    private val failedLoginLockRepository: FailedLoginLockRepository,
    private val consecutiveFailedLogins: ConsecutiveFailedLogins,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock,
    private val config: FailedLoginLockConfig
) {

    fun failedLogin(userName: String, clientAppId: String) {
        if (config.threshold <= 0) return
        val account = accountRepository.accountFor(userName) ?: return
        if (!account.accountNonLocked) return
        val failures = consecutiveFailedLogins.increment(userName, config.duration)
        if (failures >= config.threshold) {
            consecutiveFailedLogins.reset(userName)
            val now = clock.instant()
            // the repository keeps microseconds: the applied event must carry the same lock end the release reads back
            val lockedUntil = now.plus(config.duration).truncatedTo(ChronoUnit.MICROS)
            if (failedLoginLockRepository.lockUntilIfUnlocked(userName, lockedUntil)) {
                eventsDispatcher.dispatch(
                    FailedLoginLockAppliedEvent(userName, clientAppId, now, FailedLoginLockApplied(lockedUntil))
                )
            }
        }
    }

    fun passwordProven(userName: String) {
        consecutiveFailedLogins.reset(userName)
    }

    fun releaseIfExpired(account: Account, clientAppId: String): Account {
        val lockedUntil = account.lockedUntil ?: return account
        val now = clock.instant()
        if (now.isBefore(lockedUntil)) return account

        if (!failedLoginLockRepository.releaseIfLockedUntil(account.username, lockedUntil)) {
            // another login released it first, or the lock changed meanwhile: the stored account decides
            return accountRepository.accountFor(account.username) ?: account
        }
        // failures counted while the lock was being applied must not carry into the next window
        consecutiveFailedLogins.reset(account.username)
        eventsDispatcher.dispatch(
            FailedLoginLockReleasedEvent(
                account.username,
                clientAppId,
                now,
                FailedLoginLockRelease(FailedLoginLockReleaseReason.EXPIRED, lockedUntil)
            )
        )
        return account.unlock()
    }
}
