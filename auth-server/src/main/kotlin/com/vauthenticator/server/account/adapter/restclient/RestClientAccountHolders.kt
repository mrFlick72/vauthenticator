package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders

class RestClientAccountHolders(private val identityServer: IdentityServerClient) : AccountHolders {

    override fun find(username: String): AccountHolder? =
        identityServer.ask("account-lookup", mapOf("username" to username)) { answer ->
            val account = answer.get("account") ?: throw UnreadableAnswerException("account")
            if (account.isNull) null else account.accountHolder()
        }
}
