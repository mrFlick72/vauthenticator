package com.vauthenticator.communication.api

import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

const val EMAIL_TEMPLATE_READER = "admin:email-template-reader"
const val EMAIL_TEMPLATE_WRITER = "admin:email-template-writer"
const val SMS_TEMPLATE_READER = "admin:sms-template-reader"
const val SMS_TEMPLATE_WRITER = "admin:sms-template-writer"
const val WELCOME = "admin:welcome"

private const val FULL_ACCESS_SCOPE = "admin:full-access"
private const val ADMINISTRATOR_ROLE = "VAUTHENTICATOR_ADMIN"

/**
 * Checks a caller of this server's API (the templates, the Welcome Resend) against the access token the authorization server issued: it needs the
 * use case's scope, unless it is an Administrator (the full-access scope, or the administrator role among the
 * token's authorities). Only a bearer JWT is accepted.
 */
class TemplatePermissions {

    fun validate(authentication: Authentication?, scope: String) {
        val token = authentication as? JwtAuthenticationToken
            ?: throw JwtAuthenticationRequiredException("a bearer JWT is required for this use case")

        val scopes = token.token.getClaimAsStringList("scope").orEmpty()
        val authorities = token.token.getClaimAsStringList("authorities").orEmpty()
        val administrator = FULL_ACCESS_SCOPE in scopes || ADMINISTRATOR_ROLE in authorities

        if (!administrator && scope !in scopes) {
            throw InsufficientScopeException("the access token does not grant $scope")
        }
    }
}

class JwtAuthenticationRequiredException(message: String) : RuntimeException(message)

class InsufficientScopeException(message: String) : RuntimeException(message)
