package com.vauthenticator.communication.config

import com.vauthenticator.communication.adapter.event.messaging.PublishedEventListener
import com.vauthenticator.communication.adapter.event.messaging.JsonPublishedEventReader
import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.event.SendEventMessage
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class EventConfig {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun sendEventMessage(sendEMail: SendEMail, sendSms: SendSms, clock: Clock) = SendEventMessage(sendEMail, sendSms, clock)

    @Bean
    fun publishedEventListener(sendEventMessage: SendEventMessage) =
        PublishedEventListener(JsonPublishedEventReader(), sendEventMessage)

    /** The authorization server's events Channel: this server sends an email or SMS for the events it knows. */
    @Bean
    fun authorizationServerEventSubscription(
        @Value("\${communication.event-channel}") eventChannel: String,
        listener: PublishedEventListener
    ) = MessageSubscription(eventChannel, listener)

    /** The identity server's events Channel, handled the same way. */
    @Bean
    fun identityServerEventSubscription(
        @Value("\${communication.identity-event-channel}") identityEventChannel: String,
        listener: PublishedEventListener
    ) = MessageSubscription(identityEventChannel, listener)
}
