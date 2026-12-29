package com.vauthenticator.communication.config

import com.vauthenticator.communication.adapter.event.messaging.AuthorizationServerEventListener
import com.vauthenticator.communication.adapter.event.messaging.JsonAuthorizationServerEventReader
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

    /** The authorization server's events Channel: this server sends an email or SMS for the events it knows. */
    @Bean
    fun authorizationServerEventSubscription(
        @Value("\${communication.event-channel}") eventChannel: String,
        sendEventMessage: SendEventMessage
    ) = MessageSubscription(
        eventChannel,
        AuthorizationServerEventListener(JsonAuthorizationServerEventReader(), sendEventMessage)
    )
}
