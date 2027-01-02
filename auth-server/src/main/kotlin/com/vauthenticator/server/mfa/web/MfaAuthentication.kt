package com.vauthenticator.server.mfa.web

import com.vauthenticator.server.mfa.domain.MfaException
import org.springframework.security.authentication.event.AbstractAuthenticationEvent
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent
import org.springframework.security.core.Authentication
import org.springframework.security.core.AuthenticationException

class MfaFailureEvent(authentication: Authentication, exception: AuthenticationException) :
    AbstractAuthenticationFailureEvent(authentication, exception) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        return true
    }

    override fun hashCode(): Int {
        return javaClass.hashCode()
    }
}

class MfaSuccessEvent(authentication: Authentication) : AbstractAuthenticationEvent(authentication) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        return true
    }

    override fun hashCode(): Int {
        return javaClass.hashCode()
    }
}

/** A failure of the second factor as Spring Security knows it: whoever gets it has to authenticate again. */
class MfaAuthenticationException : AuthenticationException {
    constructor(message: String) : super(message)
    constructor(message: String, cause: Throwable) : super(message, cause)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        return true
    }

    override fun hashCode(): Int {
        return javaClass.hashCode()
    }
}

/**
 * Runs [block] and turns an [MfaException] into the exception Spring Security answers as a caller that is not
 * authenticated. The domain knows nothing of Spring Security, so every endpoint that can let one escape uses it.
 */
inline fun <T> orNotAuthenticated(block: () -> T): T =
    try {
        block()
    } catch (e: MfaException) {
        throw MfaAuthenticationException(e.message.orEmpty(), e)
    }
