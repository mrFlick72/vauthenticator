package com.vauthenticator.identity.config

import com.vauthenticator.identity.account.adapter.messaging.ChannelPublishingEventConsumer
import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.platform.events.ConsumingEventsCollector
import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.EventConsumerConfig
import com.vauthenticator.platform.events.LoggingEventConsumer
import com.vauthenticator.platform.events.PublishingEventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.UUID

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventConsumerConfig::class)
class EventsConfig {

    @Bean
    fun eventsDispatcher(publisher: ApplicationEventPublisher) =
        PublishingEventsDispatcher<VAuthenticatorEvent>(publisher)

    @Bean
    fun loggerEventConsumer(eventConsumerConfig: EventConsumerConfig) =
        LoggingEventConsumer<VAuthenticatorEvent>(eventConsumerConfig)

    /** The events other servers react to, on this server's events Channel (`docs/identity-server-events.md`). */
    @Bean
    fun channelPublishingEventConsumer(
        messagePublisher: MessagePublisher,
        @Value("\${event.channel:identity-server-events}") channel: String
    ) = ChannelPublishingEventConsumer(messagePublisher, channel) { UUID.randomUUID().toString() }

    @Bean
    fun eventsCollector(
        loggerEventConsumer: EventConsumer<VAuthenticatorEvent>,
        channelPublishingEventConsumer: ChannelPublishingEventConsumer,
        issueEmailVerificationChallengeUponSignUpEventConsumer: IssueEmailVerificationChallengeUponSignUpEventConsumer
    ) = ConsumingEventsCollector<VAuthenticatorEvent>(
        listOf(
            loggerEventConsumer,
            channelPublishingEventConsumer,
            // after the publisher: a sign-up is published before the verification challenge it leads to
            issueEmailVerificationChallengeUponSignUpEventConsumer
        )
    )
}
