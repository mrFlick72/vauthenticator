package com.vauthenticator.server.communication.domain

import com.vauthenticator.server.account.domain.Account

/** Asks for an email to the account holder; the communication server renders and delivers it, later. */
fun interface EMailSenderService {
    fun sendFor(account: Account, emailContext: MessageContext)
}

/** The Email Types of the communication server's request contract. */
enum class EMailType {
    WELCOME,
    EMAIL_VERIFICATION,
    RESET_PASSWORD,
    MFA;
}
