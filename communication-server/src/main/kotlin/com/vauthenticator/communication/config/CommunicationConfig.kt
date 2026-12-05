package com.vauthenticator.communication.config

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.api.TemplatePermissions
import com.vauthenticator.communication.email.adapter.JavaMailEMailDelivery
import com.vauthenticator.communication.email.domain.NoReplyEMailConfiguration
import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.management.DefaultTemplateSetUpJob
import com.vauthenticator.communication.management.TenantSetUpEndPoint
import com.vauthenticator.communication.request.adapter.JsonCommunicationRequestReader
import com.vauthenticator.communication.request.domain.CommunicationRequestHandler
import com.vauthenticator.communication.sms.adapter.SnsSmsDelivery
import com.vauthenticator.communication.sms.domain.SendSms
import com.vauthenticator.communication.template.adapter.DocumentTemplateRepository
import com.vauthenticator.communication.template.adapter.JinjavaTemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRepository
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.mail.javamail.JavaMailSender
import software.amazon.awssdk.services.sns.SnsClient
import java.time.Clock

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

    /** This server's inbox: the Channel other servers send Communication Requests to. */
    @Bean
    fun communicationRequestSubscription(
        @Value("\${communication.request-channel}") requestChannel: String,
        sendEMail: SendEMail,
        sendSms: SendSms,
        clock: Clock
    ) = MessageSubscription(
        requestChannel,
        CommunicationRequestHandler(JsonCommunicationRequestReader(), sendEMail, sendSms, clock)
    )

    @Bean
    fun templatePermissions() = TemplatePermissions()

    @Bean
    fun defaultTemplateSetUpJob(templateRepository: TemplateRepository) = DefaultTemplateSetUpJob(templateRepository)

    @Bean
    fun tenantSetUpEndPoint(defaultTemplateSetUpJob: DefaultTemplateSetUpJob) =
        TenantSetUpEndPoint(defaultTemplateSetUpJob)
}
