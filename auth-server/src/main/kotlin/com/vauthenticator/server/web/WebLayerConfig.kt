package com.vauthenticator.server.web

import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import com.vauthenticator.server.oauth2.clientapp.domain.AllowedOriginRepository
import com.vauthenticator.server.web.cors.CorsConfigurationResolver
import com.vauthenticator.server.web.cors.DynamicCorsConfigurationSource
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.springframework.web.cors.CorsConfigurationSource
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.SerializationFeature


@Configuration(proxyBeanMethods = false)
class WebLayerConfig {

    @Bean
    fun corsConfigurationResolver(allowedOriginRepository: AllowedOriginRepository): CorsConfigurationResolver =
        CorsConfigurationResolver(allowedOriginRepository)

    @Bean
    fun identityServerUnavailableFilter(authorizationServerSettings: AuthorizationServerSettings) =
        FilterRegistrationBean(
            IdentityServerUnavailableFilter(
                OrRequestMatcher(
                    listOf(
                        "/api/**",
                        authorizationServerSettings.tokenEndpoint,
                        authorizationServerSettings.oidcUserInfoEndpoint
                    ).map(PathPatternRequestMatcher::pathPattern)
                )
            )
        ).apply { order = SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1 }

    @Bean
    fun springCurrentHttpServletRequestService() =
        SpringCurrentHttpServletRequestService()

    @Bean
    fun corsConfigurationSource(corsConfigurationResolver: CorsConfigurationResolver): CorsConfigurationSource =
        DynamicCorsConfigurationSource(corsConfigurationResolver)

    @Bean
    fun jsonCustomizer(): JsonMapperBuilderCustomizer =
        JsonMapperBuilderCustomizer { builder ->
            builder.disable(DeserializationFeature.ACCEPT_EMPTY_STRING_AS_NULL_OBJECT)
            builder.disable(DeserializationFeature.ACCEPT_EMPTY_STRING_AS_NULL_OBJECT)
        }
}