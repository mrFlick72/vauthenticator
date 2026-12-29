package com.vauthenticator.communication.config

import com.vauthenticator.communication.adapter.email.javamail.JavaMailEMailDelivery
import com.vauthenticator.communication.domain.email.NoReplyEMailConfiguration
import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.mail.javamail.JavaMailSender

/** The sender address and the subject of each Email Type; the keys are the ones the authorization server used. */
@ConfigurationProperties("no-reply.email")
data class NoReplyEMailProperties(
    val from: String = "",
    val welcomeEMailSubject: String = "",
    val verificationEMailSubject: String = "",
    val resetPasswordEMailSubject: String = "",
    val mfaEMailSubject: String = ""
) {
    fun toDomain() = NoReplyEMailConfiguration(
        from = from,
        welcomeEMailSubject = welcomeEMailSubject,
        verificationEMailSubject = verificationEMailSubject,
        resetPasswordEMailSubject = resetPasswordEMailSubject,
        mfaEMailSubject = mfaEMailSubject
    )
}

@Configuration(proxyBeanMethods = false)
class EMailConfig {

    @Bean
    fun sendEMail(
        templateRepository: TemplateRepository,
        templateRenderer: TemplateRenderer,
        noReplyEMailProperties: NoReplyEMailProperties,
        mailSender: JavaMailSender
    ) = SendEMail(templateRepository, templateRenderer, noReplyEMailProperties.toDomain(), JavaMailEMailDelivery(mailSender))
}
