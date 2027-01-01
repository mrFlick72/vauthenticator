package com.vauthenticator.communication.config

import com.vauthenticator.communication.adapter.welcome.restclient.RestClientAccountReader
import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.welcome.AccountReader
import com.vauthenticator.communication.domain.welcome.ResendWelcome
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor
import org.springframework.web.client.RestClient
import java.util.UUID

/** The client registration (`spring.security.oauth2.client.registration.<id>`) this server calls the authorization server as. */
const val AUTHORIZATION_SERVER_REGISTRATION = "vauthenticator"

@Configuration(proxyBeanMethods = false)
class WelcomeConfig {

    /**
     * Reads accounts from the identity server for the Welcome Resend, as the client app
     * `vauthenticator-communication-server` of the authorization server (client credentials). The token belongs to
     * this server, not to the caller of the resend: every call uses the same principal, so one token is fetched and
     * reused until it expires.
     */
    @Bean
    fun accountReader(
        restClientBuilder: RestClient.Builder,
        clientRegistrationRepository: ClientRegistrationRepository,
        authorizedClientService: OAuth2AuthorizedClientService,
        @Value("\${communication.identity-server.base-url}") identityServerBaseUrl: String
    ): AccountReader {
        require(identityServerBaseUrl.isNotBlank()) { "communication.identity-server.base-url is blank: set it to the address of the identity server" }
        val authorizedClientManager =
            AuthorizedClientServiceOAuth2AuthorizedClientManager(clientRegistrationRepository, authorizedClientService)
                .apply { setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build()) }
        val thisServer = UsernamePasswordAuthenticationToken.unauthenticated(AUTHORIZATION_SERVER_REGISTRATION, null)
        val accessToken = OAuth2ClientHttpRequestInterceptor(authorizedClientManager).apply {
            setClientRegistrationIdResolver { AUTHORIZATION_SERVER_REGISTRATION }
            setPrincipalResolver { thisServer }
        }
        return RestClientAccountReader(
            restClientBuilder.baseUrl(identityServerBaseUrl).requestInterceptor(accessToken).build()
        )
    }

    @Bean
    fun resendWelcome(accountReader: AccountReader, sendEMail: SendEMail) =
        ResendWelcome(accountReader, sendEMail) { UUID.randomUUID().toString() }
}
