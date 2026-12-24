package com.vauthenticator.communication.config

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.api.TemplatePermissions
import com.vauthenticator.communication.email.adapter.JavaMailEMailDelivery
import com.vauthenticator.communication.email.adapter.ObservedEMailDelivery
import com.vauthenticator.communication.email.domain.NoReplyEMailConfiguration
import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.event.adapter.JsonAuthorizationServerEventReader
import com.vauthenticator.communication.event.domain.AuthorizationServerEventHandler
import com.vauthenticator.communication.management.DefaultTemplateSetUpJob
import com.vauthenticator.communication.management.TenantSetUpEndPoint
import com.vauthenticator.communication.sms.adapter.SnsSmsDelivery
import com.vauthenticator.communication.sms.domain.SendSms
import com.vauthenticator.communication.template.adapter.DocumentTemplateRepository
import com.vauthenticator.communication.template.adapter.JinjavaTemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRepository
import com.vauthenticator.communication.welcome.adapter.RestClientAccountReader
import com.vauthenticator.communication.welcome.domain.AccountReader
import com.vauthenticator.communication.welcome.domain.WelcomeResend
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import io.micrometer.observation.ObservationRegistry
import java.time.Clock
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.converter.FormHttpMessageConverter
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter
import org.springframework.web.client.RestClient
import software.amazon.awssdk.services.sns.SnsClient

/** The client registration (`spring.security.oauth2.client.registration.<id>`) this server calls the authorization server as. */
const val AUTHORIZATION_SERVER_REGISTRATION = "vauthenticator"

@Configuration(proxyBeanMethods = false)
class CommunicationConfig {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun templateRepository(documentRepository: DocumentRepository): TemplateRepository =
        DocumentTemplateRepository(documentRepository)

    @Bean
    fun templateRenderer(): TemplateRenderer = JinjavaTemplateRenderer(Jinjava())

    @Bean
    fun sendEMail(
        templateRepository: TemplateRepository,
        templateRenderer: TemplateRenderer,
        noReplyEMailConfiguration: NoReplyEMailConfiguration,
        mailSender: JavaMailSender,
        observationRegistry: ObservationRegistry
    ) = SendEMail(
        templateRepository, templateRenderer, noReplyEMailConfiguration,
        ObservedEMailDelivery(JavaMailEMailDelivery(mailSender), observationRegistry)
    )

    @Bean
    fun sendSms(templateRepository: TemplateRepository, templateRenderer: TemplateRenderer, snsClient: SnsClient) =
        SendSms(templateRepository, templateRenderer, SnsSmsDelivery(snsClient))

    /** The authorization server's events Channel: this server sends an email or SMS for the events it knows. */
    @Bean
    fun authorizationServerEventSubscription(
        @Value("\${communication.event-channel}") eventChannel: String,
        sendEMail: SendEMail,
        sendSms: SendSms,
        clock: Clock
    ) = MessageSubscription(
        eventChannel,
        AuthorizationServerEventHandler(JsonAuthorizationServerEventReader(), sendEMail, sendSms, clock)
    )

    /**
     * Reads accounts from the authorization server for the Welcome Resend, as the client app
     * `vauthenticator-communication-server` (client credentials). The token belongs to this server, not to the
     * caller of the resend: every call uses the same principal, so one token is fetched and reused until it expires.
     */
    @Bean
    fun accountReader(
        restClientBuilder: RestClient.Builder,
        clientRegistrationRepository: ClientRegistrationRepository,
        authorizedClientService: OAuth2AuthorizedClientService,
        @Value("\${communication.authorization-server.base-url}") authorizationServerBaseUrl: String
    ): AccountReader {
        val authorizedClientManager =
            AuthorizedClientServiceOAuth2AuthorizedClientManager(clientRegistrationRepository, authorizedClientService)
                .apply {
                    setAuthorizedClientProvider(
                        OAuth2AuthorizedClientProviderBuilder.builder()
                            .clientCredentials { it.accessTokenResponseClient(tokenClient(restClientBuilder.clone())) }
                            .build()
                    )
                }
        val thisServer = UsernamePasswordAuthenticationToken.unauthenticated(AUTHORIZATION_SERVER_REGISTRATION, null)
        val accessToken = OAuth2ClientHttpRequestInterceptor(authorizedClientManager).apply {
            setClientRegistrationIdResolver { AUTHORIZATION_SERVER_REGISTRATION }
            setPrincipalResolver { thisServer }
        }
        return RestClientAccountReader(
            restClientBuilder.baseUrl(authorizationServerBaseUrl).requestInterceptor(accessToken).build()
        )
    }

    /** Spring Security's own client, set up the same way, but from the server's builder: its calls show in the traces. */
    private fun tokenClient(restClientBuilder: RestClient.Builder) =
        RestClientClientCredentialsTokenResponseClient().apply {
            setRestClient(
                restClientBuilder
                    .configureMessageConverters {
                        it.addCustomConverter(FormHttpMessageConverter())
                        it.addCustomConverter(OAuth2AccessTokenResponseHttpMessageConverter())
                    }
                    .defaultStatusHandler(OAuth2ErrorResponseErrorHandler())
                    .build()
            )
        }

    @Bean
    fun welcomeResend(accountReader: AccountReader, sendEMail: SendEMail) =
        WelcomeResend(accountReader, sendEMail) { UUID.randomUUID().toString() }

    @Bean
    fun templatePermissions() = TemplatePermissions()

    @Bean
    fun defaultTemplateSetUpJob(templateRepository: TemplateRepository) = DefaultTemplateSetUpJob(templateRepository)

    @Bean
    fun tenantSetUpEndPoint(defaultTemplateSetUpJob: DefaultTemplateSetUpJob) =
        TenantSetUpEndPoint(defaultTemplateSetUpJob)
}
