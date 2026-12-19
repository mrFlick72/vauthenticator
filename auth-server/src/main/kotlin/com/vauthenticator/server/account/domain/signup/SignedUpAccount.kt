package com.vauthenticator.server.account.domain.signup

import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.server.account.domain.AccountProfile
import com.vauthenticator.server.password.domain.Password

/**
 * What a sign-up registered: the account holder's values, published as `AccountSignedUp`, and the encoded [password],
 * which only this server's password history reads and which is never published nor written anywhere.
 */
data class SignedUpAccount(val account: AccountProfile, val password: Password) : SensitivePayload
