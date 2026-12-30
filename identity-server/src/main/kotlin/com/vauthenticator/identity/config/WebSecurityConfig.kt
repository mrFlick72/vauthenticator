package com.vauthenticator.identity.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.jwt.JwtDecoder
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

/**
 * The API accepts only the authorization server's JWTs: no session, no login page. The actuator lives on the
 * management port, which is never exposed outside the cluster.
 */
@Configuration(proxyBeanMethods = false)
class WebSecurityConfig {

    // the keys are fetched with the first token, never at startup: neither server needs the other to start (ADR 0006)
    @Bean
    fun jwtDecoder(authorizationServer: AuthorizationServerProperties): JwtDecoder =
        NimbusJwtDecoder.withJwkSetUri(authorizationServer.jwkSetUri).build()

    @Bean
    fun apiSecurityFilterChain(http: HttpSecurity, cors: IdentityCorsProperties): SecurityFilterChain =
        http.securityMatcher("/api/**")
            .cors { it.configurationSource(apiCorsConfigurationSource(cors)) }
            .authorizeHttpRequests { it.anyRequest().authenticated() }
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
