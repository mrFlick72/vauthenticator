package com.vauthenticator.server.password.domain.changepassword

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.Password
import java.time.Instant

class ChangePasswordEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    password : Password
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, password)
