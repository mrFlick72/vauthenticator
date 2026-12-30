package com.vauthenticator.communication.adapter.sms.sns

import com.vauthenticator.communication.domain.message.InvalidDestinationException
import com.vauthenticator.communication.domain.sms.Sms
import com.vauthenticator.communication.domain.sms.SmsDelivery
import software.amazon.awssdk.services.sns.SnsClient
import software.amazon.awssdk.services.sns.model.InvalidParameterException
import software.amazon.awssdk.services.sns.model.InvalidParameterValueException
import software.amazon.awssdk.services.sns.model.PublishRequest

/**
 * Sends the SMS through AWS SNS. A number SNS rejects as invalid is an invalid destination; any other failure
 * (throttling, SNS unreachable) may succeed on a retry.
 */
class SnsSmsDelivery(private val snsClient: SnsClient) : SmsDelivery {

    override fun deliver(sms: Sms) {
        try {
            snsClient.publish(PublishRequest.builder().message(sms.text).phoneNumber(sms.phoneNumber).build())
        } catch (e: InvalidParameterException) {
            throw InvalidDestinationException("the phone number was refused", e)
        } catch (e: InvalidParameterValueException) {
            throw InvalidDestinationException("the phone number was refused", e)
        }
    }
}
