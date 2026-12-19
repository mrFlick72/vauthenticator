package com.vauthenticator.server.support

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent

/** Keeps the events a use case dispatches, in order, for its test to check. */
class RecordingEventsDispatcher : EventsDispatcher<VAuthenticatorEvent> {
    val dispatched = mutableListOf<VAuthenticatorEvent>()

    override fun dispatch(event: VAuthenticatorEvent) {
        dispatched.add(event)
    }
}
