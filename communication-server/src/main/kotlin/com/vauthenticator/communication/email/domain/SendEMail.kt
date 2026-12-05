package com.vauthenticator.communication.email.domain

import com.vauthenticator.communication.request.domain.EMailRequest
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.TemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRepository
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
     * @throws com.vauthenticator.communication.request.domain.InvalidDestinationException when the address can
     * never receive it; any other failure may succeed on a retry
     */
    fun deliver(email: EMail)
}

/** Renders the request's Email Template with its placeholders and hands the email over for delivery. */
class SendEMail(
    private val templateRepository: TemplateRepository,
    private val templateRenderer: TemplateRenderer,
    private val noReply: NoReplyEMailConfiguration,
    private val delivery: EMailDelivery
) {

    fun send(request: EMailRequest) {
        val template = templateRepository.emailTemplateFor(request.emailType)
        // templates address the account holder by `email`; the destination is that address
        val placeholders = mapOf("email" to request.destination) + request.placeholders
        delivery.deliver(
            EMail(
                to = request.destination,
                from = noReply.from,
                subject = noReply.subjectFor(request.emailType),
                htmlBody = templateRenderer.render(template.body, placeholders)
            )
        )
    }
}
