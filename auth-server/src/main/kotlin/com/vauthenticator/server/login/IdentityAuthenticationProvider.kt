package com.vauthenticator.server.login

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.account.domain.canBeStored
import com.vauthenticator.server.extentions.requestedClientAppId
import com.vauthenticator.server.web.CurrentHttpServletRequestService
import org.springframework.security.authentication.AccountExpiredException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.CredentialsExpiredException
import org.springframework.security.authentication.DisabledException
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.authentication.LockedException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.authentication.dao.AbstractUserDetailsAuthenticationProvider
import org.springframework.security.core.AuthenticationException
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetails

/**
 * Asks the [PasswordChecker] whether a password login is right. The check counts the failed logins, so it must run
 * once per login: this provider belongs to one authentication manager only.
 *
 * The principal is Spring's [User], without the password: sessions and stored authorizations hold it.
 */
class IdentityAuthenticationProvider(
    private val passwordChecker: PasswordChecker,
    private val currentHttpServletRequestService: CurrentHttpServletRequestService
) : AbstractUserDetailsAuthenticationProvider() {

    override fun retrieveUser(username: String, authentication: UsernamePasswordAuthenticationToken): UserDetails =
        when (val check = check(username, authentication.credentials?.toString().orEmpty())) {
            is PasswordCheck.Proven ->
                User(check.account.username, "", check.account.authorities.map(::SimpleGrantedAuthority))

            is PasswordCheck.Refused -> throw exceptionFor(check.reason)
        }

    // the check has already answered
    override fun additionalAuthenticationChecks(
        userDetails: UserDetails, authentication: UsernamePasswordAuthenticationToken
    ) = Unit

    private fun check(username: String, password: String): PasswordCheck {
        if (!username.canBeStored()) throw InternalAuthenticationServiceException("a username no account can have")
        return try {
            passwordChecker.check(
                username, password, currentHttpServletRequestService.getServletRequest().requestedClientAppId()
            )
        } catch (e: IdentityServerUnavailableException) {
            // Spring Security publishes no failure for this class
            throw InternalAuthenticationServiceException(e.message, e)
        }
    }

    private fun exceptionFor(reason: RefusalReason): AuthenticationException = when (reason) {
        RefusalReason.BAD_CREDENTIALS -> BadCredentialsException(message("badCredentials", "Bad credentials"))
        RefusalReason.LOCKED -> LockedException(message("locked", "User account is locked"))
        RefusalReason.DISABLED -> DisabledException(message("disabled", "User is disabled"))
        RefusalReason.ACCOUNT_EXPIRED -> AccountExpiredException(message("expired", "User account has expired"))
        RefusalReason.CREDENTIALS_EXPIRED ->
            CredentialsExpiredException(message("credentialsExpired", "User credentials have expired"))
    }

    private fun message(code: String, default: String): String =
        messages.getMessage("AbstractUserDetailsAuthenticationProvider.$code", default)
}
