package com.vauthenticator.server.password.domain

interface VAuthenticatorPasswordEncoder {
    fun encode(password: String): String
}

class CredentialEncodingException(message: String) : RuntimeException(message)
