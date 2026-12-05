package com.vauthenticator.communication.sms.domain

import com.vauthenticator.communication.request.domain.SmsRequest
import com.vauthenticator.communication.template.domain.TemplateRenderer
import com.vauthenticator.communication.template.domain.TemplateRepository

data class Sms(val phoneNumber: String, val text: String)

fun interface SmsDelivery {
    /**
     * @throws com.vauthenticator.communication.request.domain.InvalidDestinationException when the number can never
     * receive it; any other failure may succeed on a retry
     */
    fun deliver(sms: Sms)
}

/** Renders the request's SMS Template with its placeholders and hands the SMS over for delivery. */
class SendSms(
    private val templateRepository: TemplateRepository,
    private val templateRenderer: TemplateRenderer,
    private val delivery: SmsDelivery
) {

    fun send(request: SmsRequest) {
        val template = templateRepository.smsTemplateFor(request.smsType)
        val placeholders = mapOf("phone" to request.destination) + request.placeholders
        delivery.deliver(
            Sms(
                phoneNumber = request.destination.replace(" ", ""),
                text = templateRenderer.render(template.body, placeholders)
            )
        )
    }
}
