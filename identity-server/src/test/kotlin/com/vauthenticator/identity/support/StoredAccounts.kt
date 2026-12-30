package com.vauthenticator.identity.support

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import io.mockk.every

/**
 * Makes a mocked repository hold [stored], or no account at all, the way the real one updates it. Returns what gets
 * written: nothing when the change is refused.
 */
fun AccountRepository.holding(userName: String, stored: Account?): List<Account> {
    val written = mutableListOf<Account>()
    every { update(userName, any()) } answers {
        stored?.also { written += secondArg<(Account) -> Account>()(it) }
    }
    return written
}
