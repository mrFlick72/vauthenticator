package com.vauthenticator.identity.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.RequestAuthorizationContext

private const val INTERNAL_PATHS = "/internal/**"
private const val IDENTITY_SERVER_AUDIENCE = "vauthenticator-identity-server"
private const val INTERNAL_SCOPE = "internal:identity"

// The claims only, never a role or an authority: an Administrator is not the authorization server. It signs the token
// for its own calls (ADR 0006), so it names no account holder and no client app: no `user_name`
private val internalTokenOnly = AuthorizationManager<RequestAuthorizationContext> { authentication, _ ->
    val token = (authentication.get() as? JwtAuthenticationToken)?.token
    AuthorizationDecision(
        token != null &&
                !token.hasClaim("user_name") &&
                IDENTITY_SERVER_AUDIENCE in token.audience.orEmpty() &&
                INTERNAL_SCOPE in token.getClaimAsStringList("scope").orEmpty()
    )
}

/**
 * The internal API, which only the authorization server calls: every request under it needs the internal token, also
 * on a path no endpoint maps yet. No browser calls it, so no CORS, session or CSRF.
 */
@Configuration(proxyBeanMethods = false)
class InternalApiSecurityConfig {

    // before the chain of the API
    @Bean
    @Order(1)
    fun internalApiSecurityFilterChain(http: HttpSecurity): SecurityFilterChain =
        http.securityMatcher(INTERNAL_PATHS)
            .authorizeHttpRequests { it.anyRequest().access(internalTokenOnly) }
            .oauth2ResourceServer { it.jwt { } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .cors { it.disable() }
            .csrf { it.disable() }
            .build()
}
