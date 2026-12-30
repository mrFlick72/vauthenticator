package com.vauthenticator.communication.domain.sms

import com.vauthenticator.communication.domain.message.SmsMessage
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository

data class Sms(val phoneNumber: String, val text: String)

fun interface SmsDelivery {
    /**
     * @throws com.vauthenticator.communication.domain.message.InvalidDestinationException when the number can never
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

    fun execute(message: SmsMessage) {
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
