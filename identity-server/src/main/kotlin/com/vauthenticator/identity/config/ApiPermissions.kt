package com.vauthenticator.identity.config

import com.vauthenticator.identity.role.adapter.security.isAdministrator
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

/**
 * Checks a caller of the API against the access token the authorization server issued: it needs the use case's scope,
 * unless it is an Administrator. Only a bearer JWT is accepted.
 */
class ApiPermissions {

    fun validate(authentication: Authentication?, scope: String): JwtAuthenticationToken {
        val token = jwtAuthenticationOf(authentication)

        if (!token.isAdministrator() && scope !in token.token.getClaimAsStringList("scope").orEmpty()) {
            throw InsufficientScopeException("the access token does not grant $scope")
        }
        return token
    }

    /** For a use case any caller with an access token may run, whatever its scopes. */
    fun jwtAuthenticationOf(authentication: Authentication?): JwtAuthenticationToken =
        authentication as? JwtAuthenticationToken
            ?: throw JwtAuthenticationRequiredException("a bearer JWT is required for this use case")
}

class JwtAuthenticationRequiredException(message: String) : RuntimeException(message)

class InsufficientScopeException(message: String) : RuntimeException(message)
