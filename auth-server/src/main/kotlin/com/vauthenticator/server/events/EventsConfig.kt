package com.vauthenticator.server.events

import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.events.ConsumingEventsCollector
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.PublishingEventsDispatcher
import com.vauthenticator.platform.events.EventConsumerConfig
import com.vauthenticator.platform.events.LoggingEventConsumer
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.server.events.adapter.messaging.ChannelPublishingEventConsumer
import org.springframework.beans.factory.annotation.Value
import java.util.UUID

import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.server.account.domain.signup.SignUpEventConsumer
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordEventConsumer
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordEventConsumer
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.authentication.AuthenticationEventPublisher
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher
import org.springframework.security.authentication.event.AuthenticationFailureProviderNotFoundEvent
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException

@Configuration(proxyBeanMethods = false)
class EventsConfig(private val eventConsumerConfig: EventConsumerConfig) {

    @Bean
    fun eventsDispatcherAdapter(eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>) =
        SpringEventEventsDispatcher(eventsDispatcher)

    /**
     * Spring Security publishes nothing for the exceptions of a refused OAuth2 request. It looks an event up by the
     * exact class of the exception, so each class is named here.
     */
    @Bean
    fun authenticationEventPublisher(publisher: ApplicationEventPublisher): AuthenticationEventPublisher =
        DefaultAuthenticationEventPublisher(publisher).apply {
            setAdditionalExceptionMappings(
                mapOf(
                    OAuth2AuthenticationException::class.java to AuthenticationFailureProviderNotFoundEvent::class.java,
                    OAuth2AuthorizationCodeRequestAuthenticationException::class.java to
                            AuthenticationFailureProviderNotFoundEvent::class.java
                )
            )
        }

    @Bean
    fun eventsDispatcher(publisher: ApplicationEventPublisher) =
        PublishingEventsDispatcher<VAuthenticatorEvent>(publisher)

    @Bean
    fun eventsCollector(
        changePasswordEventConsumer: ChangePasswordEventConsumer,
        resetPasswordEventConsumer: ResetPasswordEventConsumer,
        signUpEventConsumer: SignUpEventConsumer,
        issueEmailVerificationChallengeUponSignUpEventConsumer: IssueEmailVerificationChallengeUponSignUpEventConsumer,
        loggerEventConsumer: EventConsumer<VAuthenticatorEvent>,
        channelPublishingEventConsumer: ChannelPublishingEventConsumer
    ) =
        ConsumingEventsCollector<VAuthenticatorEvent>(
            listOf(
                loggerEventConsumer,
                signUpEventConsumer,
                resetPasswordEventConsumer,
                changePasswordEventConsumer,
                // after the consumers that keep this server's own state, so a publish that fails cannot skip them
                channelPublishingEventConsumer,
                // after the publisher: a sign-up is published before the verification challenge it leads to
                issueEmailVerificationChallengeUponSignUpEventConsumer
            )
        )

    /** The events other servers react to, on this server's events Channel (`docs/authorization-server-events.md`). */
    @Bean
    fun channelPublishingEventConsumer(
        messagePublisher: MessagePublisher,
        @Value("\${event.channel:authorization-server-events}") channel: String
    ) = ChannelPublishingEventConsumer(messagePublisher, channel) { UUID.randomUUID().toString() }

    @Bean
    fun loggerEventConsumer() = LoggingEventConsumer<VAuthenticatorEvent>(eventConsumerConfig)

}