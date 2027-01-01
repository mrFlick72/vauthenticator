package com.vauthenticator.server.account.domain

/**
 * An account as this server knows it: what the internal API of the identity server answers (root ADR 0006), never its
 * password. [birthDate] is `yyyy-MM-dd`, [locale] a language tag.
 *
 * [accountNonLocked] is information only: a lock stops the next login, not the sessions and tokens given before it.
 */
data class AccountHolder(
    val username: String,
    val email: String,
    val emailVerified: Boolean,
    val firstName: String,
    val lastName: String,
    val birthDate: String?,
    val phone: String?,
    val locale: String?,
    val authorities: Set<String>,
    val groups: Set<String>,
    val enabled: Boolean,
    val accountNonLocked: Boolean,
    val mandatoryAction: AccountMandatoryAction
)

enum class AccountMandatoryAction {

    NO_ACTION,
    RESET_PASSWORD
}
