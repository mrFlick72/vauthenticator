package com.vauthenticator.server.account.domain

/**
 * The account holder's values the events of this server carry, so that a server reacting to one (the communication
 * server rendering an email) needs no account data of its own. Never the password.
 */
data class AccountProfile(
    val username: String,
    val email: String,
    val firstName: String,
    val lastName: String,
    val birthDate: String?,
    val phone: String?,
    val locale: String?,
    val enabled: Boolean,
    val authorities: Set<String>
)

fun Account.profile() = AccountProfile(
    username = username,
    email = email,
    firstName = firstName,
    lastName = lastName,
    birthDate = birthDate?.iso8601FormattedDate(),
    phone = phone?.formattedPhone()?.ifBlank { null },
    locale = locale?.formattedLocale(),
    enabled = enabled,
    authorities = authorities
)

fun AccountHolder.profile() = AccountProfile(
    username = username,
    email = email,
    firstName = firstName,
    lastName = lastName,
    birthDate = birthDate,
    phone = phone,
    locale = locale,
    enabled = enabled,
    authorities = authorities
)
