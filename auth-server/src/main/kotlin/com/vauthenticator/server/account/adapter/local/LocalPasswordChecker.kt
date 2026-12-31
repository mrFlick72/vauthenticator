package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.platform.extensions.escapedForLog
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.login.failedloginlock.FailedLoginLock
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The Password Check on this server's own accounts. It answers as `CheckPassword` of the identity server does.
 *
 * An account that cannot be read is an `IdentityServerUnavailableException`. A failure while counting is not: it
 * leaves as it is, so the login ends with an error and no Login Event.
 */
class LocalPasswordChecker(
    private val accountRepository: AccountRepository,
    private val passwordEncoder: VAuthenticatorPasswordEncoder,
    private val failedLoginLock: FailedLoginLock
) : PasswordChecker {

    private val logger = LoggerFactory.getLogger(LocalPasswordChecker::class.java)

    // made by the encoder in use, so that matching it takes as long as matching a stored hash
    private val dummyHash = passwordEncoder.encode(UUID.randomUUID().toString())

    // every answer costs one match
    override fun check(username: String, password: String, clientAppId: ClientAppId?): PasswordCheck {
        // no client app, and not the System Client: that stands for actions the server starts itself (ADR 0016)
        val client = clientAppId ?: ClientAppId.empty()
        val account = accountToCheck(username, client)
        if (account == null) {
            logger.error("Account not found for ${username.escapedForLog()} username")
            passwordEncoder.matches(password, dummyHash)
            return PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS)
        }

        logger.info("Account found for ${username.escapedForLog()} username")
        val matches = passwordEncoder.matches(password, account.password)

        // the order of Spring Security: the account's state, then the password, then whether it has expired
        return when {
            !account.accountNonLocked -> PasswordCheck.Refused(RefusalReason.LOCKED)
            !account.enabled -> PasswordCheck.Refused(RefusalReason.DISABLED)
            !account.accountNonExpired -> PasswordCheck.Refused(RefusalReason.ACCOUNT_EXPIRED)
            !matches -> {
                failedLoginLock.failedLogin(account.username, client)
                PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS)
            }
            // neither a failed login nor a success that resets the count
            !account.credentialsNonExpired -> PasswordCheck.Refused(RefusalReason.CREDENTIALS_EXPIRED)
            else -> {
                failedLoginLock.passwordProven(account.username)
                PasswordCheck.Proven(account.accountHolder())
            }
        }
    }

    // an expired Failed-Login Lock is lifted before the password is checked
    private fun accountToCheck(username: String, clientAppId: ClientAppId): Account? =
        answered { accountRepository.accountFor(username)?.let { failedLoginLock.releaseIfExpired(it, clientAppId) } }
}
