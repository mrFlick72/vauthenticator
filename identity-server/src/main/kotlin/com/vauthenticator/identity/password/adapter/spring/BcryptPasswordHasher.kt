package com.vauthenticator.identity.password.adapter.spring

import com.vauthenticator.identity.password.domain.CredentialEncodingException
import com.vauthenticator.identity.password.domain.PasswordHasher
import org.springframework.security.crypto.password.PasswordEncoder

class BcryptPasswordHasher(private val passwordEncoder: PasswordEncoder) :
    PasswordHasher {

    override fun hash(password: String): String =
        passwordEncoder.encode(password)
            ?: throw CredentialEncodingException("Unable to encode credential using BcryptPasswordHasher")

    override fun matches(password: String, hash: String): Boolean =
        passwordEncoder.matches(password, hash)
}
