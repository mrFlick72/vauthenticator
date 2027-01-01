package com.vauthenticator.server.oidc.userinfo

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.server.ServletServerHttpResponse
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.http.converter.OAuth2ErrorHttpMessageConverter
import org.springframework.security.web.authentication.AuthenticationFailureHandler

/**
 * Carries an outage through the userinfo endpoint, which turns any other exception into an `invalid_request` without
 * its cause. A class of its own: `EventsConfig` publishes an [OAuth2AuthenticationException] as a refusal.
 */
class UserInfoUnavailableException(val outage: IdentityServerUnavailableException) :
    OAuth2AuthenticationException(OAuth2Error("temporarily_unavailable"), outage)

/** Leaves an outage to `IdentityServerUnavailableFilter`; any other failure is answered as Spring's own handler does. */
class UserInfoFailureHandler : AuthenticationFailureHandler {

    private val errorConverter = OAuth2ErrorHttpMessageConverter()

    override fun onAuthenticationFailure(
        request: HttpServletRequest, response: HttpServletResponse, exception: AuthenticationException
    ) {
        if (exception is UserInfoUnavailableException) throw exception.outage

        val error = (exception as OAuth2AuthenticationException).error
        val answer = ServletServerHttpResponse(response)
        answer.setStatusCode(
            when (error.errorCode) {
                OAuth2ErrorCodes.INVALID_TOKEN -> HttpStatus.UNAUTHORIZED
                OAuth2ErrorCodes.INSUFFICIENT_SCOPE -> HttpStatus.FORBIDDEN
                else -> HttpStatus.BAD_REQUEST
            }
        )
        errorConverter.write(error, null, answer)
    }
}
