package com.vauthenticator.identity.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * The browser origins allowed to call the API, such as the management UI's. With none, no browser page on another
 * origin can call it; server-to-server calls are not affected.
 */
@ConfigurationProperties("identity.cors")
data class IdentityCorsProperties(val allowedOrigins: List<String> = emptyList())

/** Where the keys that verify the authorization server's tokens are. */
@ConfigurationProperties("identity.authorization-server")
data class AuthorizationServerProperties(val jwkSetUri: String)

// the API takes access tokens only: they are the ones with a `scope` claim
private val accessTokensOnly = OAuth2TokenValidator<Jwt> { jwt ->
    if (jwt.hasClaim("scope")) {
        OAuth2TokenValidatorResult.success()
    } else {
        OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "not an access token", null))
    }
}

/**
 * The API accepts only the authorization server's JWTs: no session, no login page. A password reset is the one request
 * without one. The actuator lives on the management port, which is never exposed outside the cluster.
 */
@Configuration(proxyBeanMethods = false)
class WebSecurityConfig {

    @Bean
    fun apiPermissions() = ApiPermissions()

    // the keys are fetched with the first token, never at startup: neither server needs the other to start (ADR 0006)
    @Bean
    fun jwtDecoder(authorizationServer: AuthorizationServerProperties): JwtDecoder =
        NimbusJwtDecoder.withJwkSetUri(authorizationServer.jwkSetUri).build().apply {
            // this replaces the default validators, so they are listed again: they refuse expired tokens
            setJwtValidator(DelegatingOAuth2TokenValidator(JwtValidators.createDefault(), accessTokensOnly))
        }

    @Bean
    fun apiSecurityFilterChain(http: HttpSecurity, cors: IdentityCorsProperties): SecurityFilterChain =
        http.securityMatcher("/api/**")
            .cors { it.configurationSource(apiCorsConfigurationSource(cors)) }
            .authorizeHttpRequests {
                // the ticket is the authorization (`auth-server/docs/adr/0008`)
                it.requestMatchers(HttpMethod.PUT, "/api/reset-password/{ticket}").permitAll()
                    .anyRequest().authenticated()
            }
            .oauth2ResourceServer { it.jwt { } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .csrf { it.disable() }
            .build()

    private fun apiCorsConfigurationSource(cors: IdentityCorsProperties) =
        UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/api/**", CorsConfiguration().apply {
                allowedOrigins = cors.allowedOrigins
                allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS")
                allowedHeaders = listOf("*")
                // no cookie is read, but the management UI calls with credentials: 'include'
                allowCredentials = true
                maxAge = 3600
            })
        }
}
