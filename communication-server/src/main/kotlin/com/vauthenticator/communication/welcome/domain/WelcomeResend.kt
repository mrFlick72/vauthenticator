package com.vauthenticator.communication.welcome.domain

import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.message.domain.EMailMessage
import com.vauthenticator.communication.template.domain.EMailType

/**
 * The Welcome Resend: an authorized client asks for an account's welcome email again, naming the account by its email
 * only. Unlike an event it carries no account values, so they are read from the authorization server (root
 * `docs/adr/0003`). The email is sent at once, not through the events Channel.
 */
class WelcomeResend(
    private val accountReader: AccountReader,
    private val sendEMail: SendEMail,
    private val idGenerator: () -> String
) {

    /** @throws AccountNotFoundException when the authorization server has no account with this email */
    fun resendTo(email: String) {
        val account = accountReader.accountFor(email)
            ?: throw AccountNotFoundException("no account with this email")
        sendEMail.send(EMailMessage(idGenerator(), EMailType.WELCOME, email, account))
    }
}

/** Reads an account's values, the ones the authorization server's events carry, from the authorization server. */
fun interface AccountReader {
    /** @return the account holder's values, or null when there is no account with this email */
    fun accountFor(email: String): Map<String, Any>?
}

class AccountNotFoundException(message: String) : RuntimeException(message)
