package com.vauthenticator.communication.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

/**
 * The template API accepts only the authorization server's JWTs: no session, no login page. Which scope a use case
 * needs is checked in its controller (`TemplatePermissions`). The actuator, including the Tenant Setup, lives on the
 * management port, which is never exposed outside the cluster.
 */
@Configuration(proxyBeanMethods = false)
class WebSecurityConfig {

    @Bean
    fun apiSecurityFilterChain(http: HttpSecurity): SecurityFilterChain =
        http.securityMatcher("/api/**")
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            .oauth2ResourceServer { it.jwt { } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .csrf { it.disable() }
            .build()

}
