package com.vauthenticator.server.account.domain.signup

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

/** Published as `AccountSignedUp` (`docs/authorization-server-events.md`), without the password. */
class SignUpEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    signedUpAccount: SignedUpAccount
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, signedUpAccount)
