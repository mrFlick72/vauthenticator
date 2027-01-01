package com.vauthenticator.server.login

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.DefaultRedirectStrategy
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler

/**
 * Sends the account holder back to the page that failed. Spring Security keeps the exception in the session, which is
 * stored in Redis, and the exception holds the login attempt with the password as typed: an empty one is kept in its
 * place, enough for the page to know that something failed.
 *
 * @param unavailableUrl where to go when nobody could tell whether the login is right: nothing failed, so nothing is kept
 */
class SessionSafeFailureHandler(
    failureUrl: String,
    private val unavailableUrl: String = failureUrl
) : AuthenticationFailureHandler {

    private val redirect = SimpleUrlAuthenticationFailureHandler(failureUrl)
    private val redirectStrategy = DefaultRedirectStrategy()

    override fun onAuthenticationFailure(
        request: HttpServletRequest, response: HttpServletResponse, exception: AuthenticationException
    ) = if (exception.cause is IdentityServerUnavailableException) {
        redirectStrategy.sendRedirect(request, response, unavailableUrl)
    } else {
        redirect.onAuthenticationFailure(request, response, BadCredentialsException("authentication failed"))
    }
}
