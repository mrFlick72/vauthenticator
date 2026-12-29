package com.vauthenticator.communication.domain.email

import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import org.springframework.boot.context.properties.ConfigurationProperties

/** The sender address and the subject of each Email Type; the keys are the ones the authorization server used. */
@ConfigurationProperties("no-reply.email")
data class NoReplyEMailConfiguration(
    val from: String = "",
    val welcomeEMailSubject: String = "",
    val verificationEMailSubject: String = "",
    val resetPasswordEMailSubject: String = "",
    val mfaEMailSubject: String = ""
) {
    fun subjectFor(emailType: EMailType) = when (emailType) {
        EMailType.WELCOME -> welcomeEMailSubject
        EMailType.EMAIL_VERIFICATION -> verificationEMailSubject
        EMailType.RESET_PASSWORD -> resetPasswordEMailSubject
        EMailType.MFA -> mfaEMailSubject
    }
}

data class EMail(val to: String, val from: String, val subject: String, val htmlBody: String)

fun interface EMailDelivery {
    /**
     * @throws com.vauthenticator.communication.domain.message.InvalidDestinationException when the address can
     * never receive it; any other failure may succeed on a retry
     */
    fun deliver(email: EMail)
}

/** Renders the message's Email Template with its placeholders and hands the email over for delivery. */
class SendEMail(
    private val templateRepository: TemplateRepository,
    private val templateRenderer: TemplateRenderer,
    private val noReply: NoReplyEMailConfiguration,
    private val delivery: EMailDelivery
) {

    fun send(message: EMailMessage) {
        val template = templateRepository.emailTemplateFor(message.emailType)
        // templates address the account holder by `email`; the destination is that address
        val placeholders = mapOf("email" to message.destination) + message.placeholders
        delivery.deliver(
            EMail(
                to = message.destination,
                from = noReply.from,
                subject = noReply.subjectFor(message.emailType),
                htmlBody = templateRenderer.render(template.body, placeholders)
            )
        )
    }
}
