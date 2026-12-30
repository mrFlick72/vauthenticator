package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent

class IssueEmailVerificationChallengeUponSignUpEventConsumer(
    private val issueEmailVerificationChallenge: IssueEmailVerificationChallenge
) : EventConsumer<VAuthenticatorEvent> {
    override fun accept(event: VAuthenticatorEvent) {
        issueEmailVerificationChallenge.execute(event.principal)
    }

    override fun handleable(event: VAuthenticatorEvent): Boolean = event is SignUpEvent
}
