package com.vauthenticator.identity.password.domain

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class PasswordTest {

    @Test
    fun `a password never shows its content`() {
        assertFalse(Password("A_SECRET").toString().contains("A_SECRET"))
    }
}
