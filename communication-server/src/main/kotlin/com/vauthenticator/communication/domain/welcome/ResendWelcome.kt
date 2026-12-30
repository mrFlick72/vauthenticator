package com.vauthenticator.communication.domain.welcome

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.template.EMailType

/**
 * The Welcome Resend: an authorized client asks for an account's welcome email again, naming the account by its email
 * only. Unlike an event it carries no account values, so they are read from the authorization server (root
 * `docs/adr/0003`). The email is sent at once, not through the events Channel.
 */
class ResendWelcome(
    private val accountReader: AccountReader,
    private val sendEMail: SendEMail,
    private val idGenerator: () -> String
) {

    /** @throws AccountNotFoundException when the authorization server has no account with this email */
    fun execute(email: String) {
        val account = accountReader.accountFor(email)
            ?: throw AccountNotFoundException("no account with this email")
        sendEMail.execute(EMailMessage(idGenerator(), EMailType.WELCOME, email, account))
    }
}

/** Reads an account's values, the ones the authorization server's events carry, from the authorization server. */
fun interface AccountReader {
    /** @return the account holder's values, or null when there is no account with this email */
    fun accountFor(email: String): Map<String, Any>?
}

class AccountNotFoundException(message: String) : RuntimeException(message)
