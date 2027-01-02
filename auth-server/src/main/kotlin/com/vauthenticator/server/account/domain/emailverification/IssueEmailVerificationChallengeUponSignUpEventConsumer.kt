package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.signup.SignUpEvent

class IssueEmailVerificationChallengeUponSignUpEventConsumer(
    private val issueEmailVerificationChallenge: IssueEmailVerificationChallenge
) : EventConsumer<VAuthenticatorEvent> {
    override fun accept(event: VAuthenticatorEvent) {
        issueEmailVerificationChallenge.issueFor(event.principal)
    }

    override fun handleable(event: VAuthenticatorEvent): Boolean = event is SignUpEvent

}