package com.vauthenticator.communication.config

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.adapter.email.javamail.JavaMailEMailDelivery
import com.vauthenticator.communication.adapter.event.messaging.AuthorizationServerEventListener
import com.vauthenticator.communication.adapter.event.messaging.JsonAuthorizationServerEventReader
import com.vauthenticator.communication.adapter.sms.sns.SnsSmsDelivery
import com.vauthenticator.communication.adapter.template.classpath.ClasspathDefaultTemplateReader
import com.vauthenticator.communication.adapter.template.document.DocumentTemplateRepository
import com.vauthenticator.communication.adapter.template.jinjava.JinjavaTemplateRenderer
import com.vauthenticator.communication.adapter.welcome.restclient.RestClientAccountReader
import com.vauthenticator.communication.api.TemplatePermissions
import com.vauthenticator.communication.domain.email.NoReplyEMailConfiguration
import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.event.SendEventMessage
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.communication.domain.template.SetUpDefaultTemplates
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import com.vauthenticator.communication.domain.welcome.AccountReader
import com.vauthenticator.communication.domain.welcome.WelcomeResend
import com.vauthenticator.communication.management.TenantSetUpEndPoint
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor
import org.springframework.web.client.RestClient
import software.amazon.awssdk.services.sns.SnsClient
import java.time.Clock
import java.util.UUID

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
        mailSender: JavaMailSender
    ) = SendEMail(templateRepository, templateRenderer, noReplyEMailConfiguration, JavaMailEMailDelivery(mailSender))

    @Bean
    fun sendSms(templateRepository: TemplateRepository, templateRenderer: TemplateRenderer, snsClient: SnsClient) =
        SendSms(templateRepository, templateRenderer, SnsSmsDelivery(snsClient))

    @Bean
    fun sendEventMessage(sendEMail: SendEMail, sendSms: SendSms, clock: Clock) = SendEventMessage(sendEMail, sendSms, clock)

    /** The authorization server's events Channel: this server sends an email or SMS for the events it knows. */
    @Bean
    fun authorizationServerEventSubscription(
        @Value("\${communication.event-channel}") eventChannel: String,
        sendEventMessage: SendEventMessage
    ) = MessageSubscription(
        eventChannel,
        AuthorizationServerEventListener(JsonAuthorizationServerEventReader(), sendEventMessage)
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
                .apply { setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build()) }
        val thisServer = UsernamePasswordAuthenticationToken.unauthenticated(AUTHORIZATION_SERVER_REGISTRATION, null)
        val accessToken = OAuth2ClientHttpRequestInterceptor(authorizedClientManager).apply {
            setClientRegistrationIdResolver { AUTHORIZATION_SERVER_REGISTRATION }
            setPrincipalResolver { thisServer }
        }
        return RestClientAccountReader(
            restClientBuilder.baseUrl(authorizationServerBaseUrl).requestInterceptor(accessToken).build()
        )
    }

    @Bean
    fun welcomeResend(accountReader: AccountReader, sendEMail: SendEMail) =
        WelcomeResend(accountReader, sendEMail) { UUID.randomUUID().toString() }

    @Bean
    fun templatePermissions() = TemplatePermissions()

    @Bean
    fun setUpDefaultTemplates(templateRepository: TemplateRepository) =
        SetUpDefaultTemplates(ClasspathDefaultTemplateReader(), templateRepository)

    @Bean
    fun tenantSetUpEndPoint(setUpDefaultTemplates: SetUpDefaultTemplates) = TenantSetUpEndPoint(setUpDefaultTemplates)
}
