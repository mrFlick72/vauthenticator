package com.vauthenticator.identity.password.domain.resetpassword

import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

/** That is all there is to say: no event carries a password, even hashed. */
data object PasswordWasReset

class ResetPasswordEvent(userName: String, clientAppId: String, timeStamp: Instant) :
    VAuthenticatorEvent(userName, clientAppId, timeStamp, PasswordWasReset)
