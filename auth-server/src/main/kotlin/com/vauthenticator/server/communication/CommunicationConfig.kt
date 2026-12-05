package com.vauthenticator.server.communication

import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.server.communication.adapter.messaging.MessagingCommunicationRequestSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSender
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.UUID

/** Every email and SMS is a Communication Request published on the communication server's request Channel. */
@Configuration(proxyBeanMethods = false)
class CommunicationConfig {

    @Bean
    fun communicationRequestSender(
        messagePublisher: MessagePublisher,
        @Value("\${communication.request-channel:communication-requests}") requestChannel: String
    ): CommunicationRequestSender = MessagingCommunicationRequestSender(messagePublisher, requestChannel)
}

val communicationRequestIds: () -> String = { UUID.randomUUID().toString() }
