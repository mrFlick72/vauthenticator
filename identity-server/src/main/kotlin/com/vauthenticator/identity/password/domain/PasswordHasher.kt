package com.vauthenticator.identity.password.domain

interface PasswordHasher {
    fun hash(password: String): String

    fun matches(password: String, hash: String): Boolean
}

class CredentialEncodingException(message: String) : RuntimeException(message)
