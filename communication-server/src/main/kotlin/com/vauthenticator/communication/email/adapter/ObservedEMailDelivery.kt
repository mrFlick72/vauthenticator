package com.vauthenticator.communication.email.adapter

import com.vauthenticator.communication.email.domain.EMail
import com.vauthenticator.communication.email.domain.EMailDelivery
import com.vauthenticator.platform.telemetry.outgoingCall
import io.micrometer.observation.ObservationRegistry

/** Times the delivery of an email and shows it in the trace, saying nothing about the email itself. */
class ObservedEMailDelivery(private val delivery: EMailDelivery, private val registry: ObservationRegistry) :
    EMailDelivery {

    override fun deliver(email: EMail) =
        outgoingCall(registry, "smtp.send", "smtp send", "SMTP").observe { delivery.deliver(email) }
}
