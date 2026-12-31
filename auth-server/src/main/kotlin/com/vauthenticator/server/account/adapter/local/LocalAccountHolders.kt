package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException

/** The accounts of this server's own database. */
class LocalAccountHolders(private val accountRepository: AccountRepository) : AccountHolders {

    override fun find(username: String): AccountHolder? =
        answered { accountRepository.accountFor(username)?.accountHolder() }
}

/** A read that fails is not an answer, and says so as the port does. */
internal fun <T> answered(read: () -> T): T =
    try {
        read()
    } catch (e: RuntimeException) {
        throw IdentityServerUnavailableException("the account could not be read", e)
    }

fun Account.accountHolder() = AccountHolder(
    username = username,
    email = email,
    emailVerified = emailVerified,
    firstName = firstName,
    lastName = lastName,
    birthDate = birthDate?.iso8601FormattedDate(),
    phone = phone?.formattedPhone()?.ifBlank { null },
    locale = locale?.formattedLocale(),
    authorities = authorities,
    groups = groups,
    enabled = enabled,
    accountNonLocked = accountNonLocked,
    mandatoryAction = mandatoryAction
)
