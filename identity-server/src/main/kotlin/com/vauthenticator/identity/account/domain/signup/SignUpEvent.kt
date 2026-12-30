package com.vauthenticator.identity.account.domain.signup

import com.vauthenticator.identity.account.domain.AccountProfile
import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

/** What a signup registered. It is personal data, so it is never written to the log. */
data class SignedUpAccount(val account: AccountProfile) : SensitivePayload {
    override fun toString(): String = "SignedUpAccount(*****)"
}

class SignUpEvent(userName: String, clientAppId: String, timeStamp: Instant, signedUpAccount: SignedUpAccount) :
    VAuthenticatorEvent(userName, clientAppId, timeStamp, signedUpAccount)
