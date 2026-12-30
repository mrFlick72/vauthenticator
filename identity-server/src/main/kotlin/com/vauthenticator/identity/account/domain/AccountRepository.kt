package com.vauthenticator.identity.account.domain

interface AccountRepository {
    fun accountFor(username: String): Account?

    /**
     * Changes a stored account: [change] gets it as the database holds it, locked against other updates until what
     * it returns is written. The password is never written. An exception thrown by [change] writes nothing.
     *
     * Two writes happen outside it: `AccountPasswords` writes the password, and a completed mandatory change clears
     * the mandatory action with it; conditional `UPDATE`s apply the Failed-Login Lock and release it when it expires.
     *
     * @return the account as it was before the change, or null, without calling [change], when there is none
     * @throws AccountUsernameChangeException when [change] returns another username
     */
    fun update(username: String, change: (Account) -> Account): Account?

    /**
     * @throws AccountRegistrationException when the account already exists
     */
    fun create(account: Account, passwordHash: String)

    /**
     * Keyset pagination ordered by username: returns up to [size] usernames matching [pattern] that come strictly
     * after [after], or the first page when [after] is null.
     */
    fun findUserNamesMatching(pattern: AccountPattern, after: String?, size: Int): List<String>
}

class AccountRegistrationException(message: String) : RuntimeException(message)

class AccountUsernameChangeException(message: String) : RuntimeException(message)
