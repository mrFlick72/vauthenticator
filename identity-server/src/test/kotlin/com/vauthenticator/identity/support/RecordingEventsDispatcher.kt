package com.vauthenticator.identity.support

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent

class RecordingEventsDispatcher : EventsDispatcher<VAuthenticatorEvent> {
    val dispatched = mutableListOf<VAuthenticatorEvent>()

    override fun dispatch(event: VAuthenticatorEvent) {
        dispatched += event
    }
}
