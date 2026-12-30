package com.vauthenticator.identity.support

import com.vauthenticator.identity.password.domain.PasswordHasher

/** Shows what was hashed, so a test can tell a hash from a password. */
val aPasswordHasher: PasswordHasher = object : PasswordHasher {
    override fun hash(password: String) = "hash-of-$password"

    override fun matches(password: String, hash: String) = hash == hash(password)
}
