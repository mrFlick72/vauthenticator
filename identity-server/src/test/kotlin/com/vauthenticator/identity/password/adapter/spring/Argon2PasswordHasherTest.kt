package com.vauthenticator.identity.password.adapter.spring

import com.vauthenticator.identity.password.domain.CredentialEncodingException
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.security.crypto.password.PasswordEncoder

@ExtendWith(MockKExtension::class)
class Argon2PasswordHasherTest {

    @MockK
    lateinit var passwordEncoder: PasswordEncoder

    @Test
    fun `when delegated encoder returns a value`() {
        val underTest = Argon2PasswordHasher(passwordEncoder)

        every { passwordEncoder.encode("secret") } returns "encoded-secret"

        assertEquals("encoded-secret", underTest.hash("secret"))
    }

    @Test
    fun `when delegated encoder returns null`() {
        val underTest = Argon2PasswordHasher(passwordEncoder)

        every { passwordEncoder.encode("secret") } returns null

        val exception = assertThrows(CredentialEncodingException::class.java) {
            underTest.hash("secret")
        }

        assertEquals(
            "Unable to encode credential using Argon2PasswordHasher",
            exception.message
        )
    }
}
