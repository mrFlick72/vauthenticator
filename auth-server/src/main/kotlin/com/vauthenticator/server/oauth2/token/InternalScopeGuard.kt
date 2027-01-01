package com.vauthenticator.server.oauth2.token

import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer

/**
 * No client app gets a token with the internal scope, which is reserved to this server's own token (root ADR 0006).
 * It reads the claim the token is about to have, so it runs after everything else that adds claims.
 */
class InternalScopeGuard : OAuth2TokenCustomizer<JwtEncodingContext> {

    override fun customize(context: JwtEncodingContext) {
        context.claims.claims { claims ->
            if (hasTheInternalScope(claims["scope"])) {
                throw OAuth2AuthenticationException(
                    OAuth2Error(OAuth2ErrorCodes.INVALID_SCOPE, "the scope is reserved to the authorization server", null)
                )
            }
        }
    }
}

private val BLANKS = "\\s+".toRegex()

// a list, a set, an array, or a text with the scopes separated by spaces
internal fun hasTheInternalScope(scopeClaim: Any?): Boolean = when (scopeClaim) {
    null -> false
    is Iterable<*> -> scopeClaim.any(::hasTheInternalScope)
    is Array<*> -> scopeClaim.any(::hasTheInternalScope)
    else -> Scope.INTERNAL_IDENTITY.content in scopeClaim.toString().split(BLANKS)
}
