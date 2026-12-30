package com.vauthenticator.identity.password.domain

interface PasswordHistoryRepository {

    /** @throws PasswordHistoryException when the history already has this password */
    fun store(userName: String, password: Password)
    fun load(userName: String): List<Password>

}

class PasswordHistoryException(message: String) : RuntimeException(message)
