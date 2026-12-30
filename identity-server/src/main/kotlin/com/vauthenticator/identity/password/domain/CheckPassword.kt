package com.vauthenticator.identity.password.domain

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLock
import java.util.UUID

enum class RefusalReason { BAD_CREDENTIALS, LOCKED, DISABLED, ACCOUNT_EXPIRED, CREDENTIALS_EXPIRED }

sealed interface PasswordCheck {
    data class Proven(val account: Account) : PasswordCheck
    data class Refused(val reason: RefusalReason) : PasswordCheck
}

/**
 * The Password Check. [accountRepository] has to read the database, never a cache: a lock, a changed role or a
 * changed state counts at once.
 */
class CheckPassword(
    private val accountRepository: AccountRepository,
    private val accountPasswords: AccountPasswords,
    private val passwordHasher: PasswordHasher,
    private val failedLoginLock: FailedLoginLock
) {
    // made by the hasher in use, so that matching it takes as long as matching a stored hash
    private val dummyHash = passwordHasher.hash(UUID.randomUUID().toString())

    /**
     * Every answer costs one match, so that its time tells neither whether the account exists nor its state.
     *
     * @param clientAppId the client app of the login, null when it has none
     */
    fun execute(username: String, password: String, clientAppId: String?): PasswordCheck {
        val client = clientAppId.orEmpty()
        val stored = accountRepository.accountFor(username)
        if (stored == null) {
            passwordHasher.matches(password, dummyHash)
            return PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS)
        }

        val account = failedLoginLock.releaseIfExpired(stored, client)
        val hash = accountPasswords.hashOf(account.username)
        val matches = passwordHasher.matches(password, hash ?: dummyHash) && hash != null

        // the order of Spring Security, which the authorization server's login has always had
        return when {
            !account.accountNonLocked -> PasswordCheck.Refused(RefusalReason.LOCKED)
            !account.enabled -> PasswordCheck.Refused(RefusalReason.DISABLED)
            !account.accountNonExpired -> PasswordCheck.Refused(RefusalReason.ACCOUNT_EXPIRED)
            !matches -> {
                failedLoginLock.failedLogin(account.username, client)
                PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS)
            }
            // as before, neither a failed login nor the success that resets the count
            !account.credentialsNonExpired -> PasswordCheck.Refused(RefusalReason.CREDENTIALS_EXPIRED)
            else -> {
                failedLoginLock.passwordProven(account.username)
                PasswordCheck.Proven(account)
            }
        }
    }
}
