package com.vauthenticator.server.password.domain.changepassword

import org.springframework.security.authentication.event.AbstractAuthenticationEvent
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent
import org.springframework.security.core.Authentication
import org.springframework.security.core.AuthenticationException

class ChangePasswordFailureEvent(authentication: Authentication, exception: AuthenticationException) :
    AbstractAuthenticationFailureEvent(authentication, exception) {}

class ChangePasswordSuccessEvent(authentication: Authentication) : AbstractAuthenticationEvent(authentication) {}

class ChangePasswordException(message: String) : AuthenticationException(message)
