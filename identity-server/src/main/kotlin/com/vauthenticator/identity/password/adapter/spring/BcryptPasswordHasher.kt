package com.vauthenticator.identity.password.adapter.spring

import com.vauthenticator.identity.password.domain.CredentialEncodingException
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import org.springframework.security.crypto.password.PasswordEncoder

// what bcrypt reads of a password
private const val MAX_PASSWORD_BYTES = 72

class BcryptPasswordHasher(private val passwordEncoder: PasswordEncoder) :
    PasswordHasher {

    override fun hash(password: String): String {
        if (password.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) {
            throw PasswordPolicyViolation("the password should be at most $MAX_PASSWORD_BYTES bytes long")
        }
        return passwordEncoder.encode(password)
            ?: throw CredentialEncodingException("Unable to encode credential using BcryptPasswordHasher")
    }

    override fun matches(password: String, hash: String): Boolean =
        passwordEncoder.matches(password, hash)
}
