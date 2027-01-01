package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId

private enum class Outcome { PROVEN, REFUSED }

class RestClientPasswordChecker(private val identityServer: IdentityServerClient) : PasswordChecker {

    override fun check(username: String, password: String, clientAppId: ClientAppId?): PasswordCheck {
        val request = mapOf(
            "username" to username,
            "password" to password,
            "clientAppId" to clientAppId?.content,
            "context" to currentContext()
        )
        return identityServer.ask("password-check", request) { answer ->
            when (answer.oneOf<Outcome>("outcome")) {
                Outcome.PROVEN -> PasswordCheck.Proven(
                    answer.get("account")?.accountHolder() ?: throw UnreadableAnswerException("account")
                )

                Outcome.REFUSED -> PasswordCheck.Refused(answer.oneOf("reason"))
            }
        }
    }
}
