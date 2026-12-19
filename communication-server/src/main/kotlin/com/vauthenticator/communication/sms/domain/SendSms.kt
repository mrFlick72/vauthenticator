package com.vauthenticator.communication.sms.domain

import com.vauthenticator.communication.message.domain.SmsMessage
import com.vauthenticator.communication.template.domain.TemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRepository

data class Sms(val phoneNumber: String, val text: String)

fun interface SmsDelivery {
    /**
     * @throws com.vauthenticator.communication.message.domain.InvalidDestinationException when the number can never
     * receive it; any other failure may succeed on a retry
     */
    fun deliver(sms: Sms)
}

/** Renders the message's SMS Template with its placeholders and hands the SMS over for delivery. */
class SendSms(
    private val templateRepository: TemplateRepository,
    private val templateRenderer: TemplateRenderer,
    private val delivery: SmsDelivery
) {

    fun send(message: SmsMessage) {
        val template = templateRepository.smsTemplateFor(message.smsType)
        val placeholders = mapOf("phone" to message.destination) + message.placeholders
        delivery.deliver(
            Sms(
                phoneNumber = message.destination.replace(" ", ""),
                text = templateRenderer.render(template.body, placeholders)
            )
        )
    }
}
