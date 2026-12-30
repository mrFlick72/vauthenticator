package com.vauthenticator.identity.config

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

/** The account holder the access token was issued for. The authorization server names it here, not in `sub`. */
fun JwtAuthenticationToken.accountHolder(): String {
    val userName = token.getClaimAsString("user_name")
        ?: throw JwtAuthenticationRequiredException("the access token names no account holder")
    if (userName == token.audience?.firstOrNull()) {
        throw NotAnAccountHolderException("the access token names no account holder")
    }
    return userName
}

/** The client app the access token was issued to: the first of its audiences. */
fun JwtAuthenticationToken.clientAppId(): String =
    token.audience?.firstOrNull() ?: throw ClientAppIdMissingException("the access token names no client app")

class ClientAppIdMissingException(message: String) : RuntimeException(message)

class NotAnAccountHolderException(message: String) : RuntimeException(message)
