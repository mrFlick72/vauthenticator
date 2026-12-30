package com.vauthenticator.identity.role.adapter.security

import com.vauthenticator.identity.role.domain.Role
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

private const val FULL_ACCESS_SCOPE = "admin:full-access"

/**
 * An Administrator: a client app acting with the Full-Access Scope, or an account holder with the Administrator Role.
 * Both are read from the claims of an access token; the `JwtDecoder` of `WebSecurityConfig` accepts no other kind.
 */
fun JwtAuthenticationToken.isAdministrator(): Boolean =
    FULL_ACCESS_SCOPE in token.getClaimAsStringList("scope").orEmpty() ||
        Role.adminRole().name in token.getClaimAsStringList("authorities").orEmpty()
