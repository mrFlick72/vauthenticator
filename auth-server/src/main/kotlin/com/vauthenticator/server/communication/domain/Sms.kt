package com.vauthenticator.server.communication.domain

import com.vauthenticator.server.account.domain.Account

/** Asks for an SMS to the account holder; the communication server renders and delivers it, later. */
fun interface SmsSenderService {
    fun sendFor(account: Account, smsContext: MessageContext)
}

/** The SMS Types of the communication server's request contract. */
enum class SmsType {
    MFA;
}
