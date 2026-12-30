package com.vauthenticator.identity.password.domain.changepassword

import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

/** That is all there is to say: no event carries a password, even hashed. */
data object PasswordWasChanged

class ChangePasswordEvent(userName: String, clientAppId: String, timeStamp: Instant) :
    VAuthenticatorEvent(userName, clientAppId, timeStamp, PasswordWasChanged)
