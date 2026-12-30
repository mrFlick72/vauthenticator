package com.vauthenticator.identity.password.domain

/** The password of an account, which [com.vauthenticator.identity.account.domain.Account] does not hold. */
interface AccountPasswords {
    /** @return null when there is no account */
    fun hashOf(username: String): String?

    /** @throws UnknownAccountPasswordException when there is no account */
    fun change(username: String, hash: String)

    /**
     * [change], and the account has no mandatory action any more: both are written together.
     *
     * @throws UnknownAccountPasswordException when there is no account
     */
    fun completeMandatoryChange(username: String, hash: String)
}

class UnknownAccountPasswordException(message: String) : RuntimeException(message)
