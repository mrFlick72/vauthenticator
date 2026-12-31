package com.vauthenticator.server.oauth2.token

import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidationException

private const val REFUSAL = "the internal token is for the identity server only"

/** The internal token is for the identity server (root ADR 0006): this server's own APIs answer `401` to it. */
class InternalTokenRefusingJwtDecoder(private val delegate: JwtDecoder) : JwtDecoder {

    override fun decode(token: String): Jwt {
        val jwt = delegate.decode(token)
        if (hasTheInternalScope(jwt.claims["scope"])) {
            throw JwtValidationException(REFUSAL, listOf(OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, REFUSAL, null)))
        }
        return jwt
    }
}
