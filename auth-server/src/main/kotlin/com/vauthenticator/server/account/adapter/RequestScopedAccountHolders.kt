package com.vauthenticator.server.account.adapter

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

private const val ANSWERS = "com.vauthenticator.server.account.adapter.RequestScopedAccountHolders.answers"

/**
 * Asks [delegate] once per username in one HTTP request, and again in the next: nothing is kept longer, so a change to
 * an account is seen at once. Without a request nothing is remembered, and a failure never is.
 */
class RequestScopedAccountHolders(private val delegate: AccountHolders) : AccountHolders {

    override fun find(username: String): AccountHolder? {
        val answers = answers() ?: return delegate.find(username)
        // "no such account" is an answer too
        if (username !in answers) answers[username] = delegate.find(username)
        return answers[username]
    }

    fun remember(account: AccountHolder) {
        answers()?.set(account.username, account)
    }

    fun forget() {
        answers()?.clear()
    }

    private fun answers(): MutableMap<String, AccountHolder?>? {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return null
        @Suppress("UNCHECKED_CAST")
        return request.getAttribute(ANSWERS) as MutableMap<String, AccountHolder?>?
            ?: mutableMapOf<String, AccountHolder?>().also { request.setAttribute(ANSWERS, it) }
    }
}

/** A check can lift or apply a lock; the account it proves is the one the rest of the login goes on with. */
class ForgettingPasswordChecker(
    private val delegate: PasswordChecker,
    private val accountHolders: RequestScopedAccountHolders
) : PasswordChecker {

    override fun check(username: String, password: String, clientAppId: ClientAppId?): PasswordCheck =
        accountHolders.forgetAfter { delegate.check(username, password, clientAppId) }
            .also { if (it is PasswordCheck.Proven) accountHolders.remember(it.account) }
}

class ForgettingAccountFlows(
    private val delegate: AccountFlows,
    private val accountHolders: RequestScopedAccountHolders
) : AccountFlows {

    override fun signUp(newAccount: NewAccount, clientAppId: ClientAppId) =
        accountHolders.forgetAfter { delegate.signUp(newAccount, clientAppId) }

    override fun issueResetPasswordChallenge(email: String) =
        accountHolders.forgetAfter { delegate.issueResetPasswordChallenge(email) }

    override fun resetPassword(ticket: String, newPassword: String) =
        accountHolders.forgetAfter { delegate.resetPassword(ticket, newPassword) }

    override fun verifyEmail(ticket: String) =
        accountHolders.forgetAfter { delegate.verifyEmail(ticket) }

    override fun completeMandatoryPasswordChange(username: String, newPassword: String) =
        accountHolders.forgetAfter { delegate.completeMandatoryPasswordChange(username, newPassword) }
}

// also after a failure: what was asked may have been done before the answer was lost
private fun <T> RequestScopedAccountHolders.forgetAfter(change: () -> T): T =
    try {
        change()
    } finally {
        forget()
    }
