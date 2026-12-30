package com.vauthenticator.identity.support

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

object SecurityFixture {

    /** An access token with exactly these claims, so a test can leave any of them out. */
    fun principalWithClaims(claims: Map<String, Any>) = JwtAuthenticationToken(
        Jwt.withTokenValue("an-access-token")
            .header("alg", "RS256")
            .claims { it.putAll(claims) }
            .build()
    )

    // this server reads the `authorities` claim
    fun principalFor(
        clientAppId: String,
        email: String,
        authorities: List<String> = emptyList(),
        scopes: List<String> = emptyList()
    ) = principalWithClaims(
        mapOf("aud" to clientAppId, "user_name" to email, "authorities" to authorities, "scope" to scopes)
    )

    fun m2mPrincipalFor(clientAppId: String, scopes: List<String> = emptyList()) =
        principalWithClaims(mapOf("aud" to clientAppId, "scope" to scopes))

    /** An account holder logged in with a browser session, which the API never accepts. */
    fun principalFor(mail: String, authorities: List<String> = listOf("USER")): UsernamePasswordAuthenticationToken =
        UsernamePasswordAuthenticationToken.authenticated(mail, "", authorities.map(::SimpleGrantedAuthority))
}
