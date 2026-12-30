package com.vauthenticator.identity.config

import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.platform.events.ConsumingEventsCollector
import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.EventConsumerConfig
import com.vauthenticator.platform.events.LoggingEventConsumer
import com.vauthenticator.platform.events.PublishingEventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** The events of this server stay in its process: nothing is published on a Channel. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventConsumerConfig::class)
class EventsConfig {

    @Bean
    fun eventsDispatcher(publisher: ApplicationEventPublisher) =
        PublishingEventsDispatcher<VAuthenticatorEvent>(publisher)

    @Bean
    fun loggerEventConsumer(eventConsumerConfig: EventConsumerConfig) =
        LoggingEventConsumer<VAuthenticatorEvent>(eventConsumerConfig)

    @Bean
    fun eventsCollector(
        loggerEventConsumer: EventConsumer<VAuthenticatorEvent>,
        issueEmailVerificationChallengeUponSignUpEventConsumer: IssueEmailVerificationChallengeUponSignUpEventConsumer
    ) = ConsumingEventsCollector<VAuthenticatorEvent>(
        listOf(loggerEventConsumer, issueEmailVerificationChallengeUponSignUpEventConsumer)
    )
}
