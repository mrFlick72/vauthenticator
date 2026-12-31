package com.vauthenticator.server.account.domain

interface AccountHolders {
    /**
     * @return null only when the account does not exist
     * @throws IdentityServerUnavailableException when there is no answer
     */
    fun find(username: String): AccountHolder?
}

/** Whatever is not an answer about an account: never to be taken for "no such account" or "wrong password". */
class IdentityServerUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
