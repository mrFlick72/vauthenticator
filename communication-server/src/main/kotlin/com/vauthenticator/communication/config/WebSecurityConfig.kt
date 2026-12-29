package com.vauthenticator.communication.config

import com.vauthenticator.communication.api.TemplatePermissions
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * The browser origins allowed to call the template API, such as the management UI's. With none, no browser page on
 * another origin can call it; server-to-server calls are not affected.
 */
@ConfigurationProperties("communication.cors")
data class CommunicationCorsProperties(val allowedOrigins: List<String> = emptyList())

/**
 * The template API accepts only the authorization server's JWTs: no session, no login page. Which scope a use case
 * needs is checked in its controller (`TemplatePermissions`). The actuator, including the Tenant Setup, lives on the
 * management port, which is never exposed outside the cluster.
 */
@Configuration(proxyBeanMethods = false)
class WebSecurityConfig {

    @Bean
    fun templatePermissions() = TemplatePermissions()

    @Bean
    fun apiSecurityFilterChain(http: HttpSecurity, cors: CommunicationCorsProperties): SecurityFilterChain =
        http.securityMatcher("/api/**")
            .cors { it.configurationSource(apiCorsConfigurationSource(cors)) }
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            .oauth2ResourceServer { it.jwt { } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .csrf { it.disable() }
            .build()

    private fun apiCorsConfigurationSource(cors: CommunicationCorsProperties) =
        UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/api/**", CorsConfiguration().apply {
                allowedOrigins = cors.allowedOrigins
                allowedMethods = listOf("GET", "PUT", "OPTIONS")
                allowedHeaders = listOf("*")
                allowCredentials = true
                maxAge = 3600
            })
        }
}
