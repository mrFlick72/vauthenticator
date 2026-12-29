package com.vauthenticator.communication.adapter.email.javamail

import com.vauthenticator.communication.domain.email.EMail
import com.vauthenticator.communication.domain.email.EMailDelivery
import com.vauthenticator.communication.domain.message.InvalidDestinationException
import jakarta.mail.SendFailedException
import jakarta.mail.internet.AddressException
import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper

/**
 * Sends the email over SMTP. An address that is malformed, or that the server refuses, is an invalid destination;
 * any other failure (the SMTP server down or busy) may succeed on a retry.
 */
class JavaMailEMailDelivery(private val mailSender: JavaMailSender) : EMailDelivery {

    override fun deliver(email: EMail) {
        val mimeMessage = mailSender.createMimeMessage()
        try {
            MimeMessageHelper(mimeMessage, "utf-8").apply {
                setText(email.htmlBody, true)
                setTo(email.to)
                setSubject(email.subject)
                setFrom(email.from)
            }
        } catch (e: AddressException) {
            throw InvalidDestinationException("the email address is malformed", e)
        }

        try {
            mailSender.send(mimeMessage)
        } catch (e: MailSendException) {
            if (e.messageExceptions.any { it is SendFailedException && !it.invalidAddresses.isNullOrEmpty() }) {
                throw InvalidDestinationException("the email address was refused", e)
            }
            throw e
        }
    }
}
