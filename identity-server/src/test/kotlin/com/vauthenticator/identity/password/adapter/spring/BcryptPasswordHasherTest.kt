package com.vauthenticator.identity.password.adapter.spring

import com.vauthenticator.identity.password.domain.CredentialEncodingException
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder

@ExtendWith(MockKExtension::class)
class BcryptPasswordHasherTest {

    @MockK
    lateinit var passwordEncoder: PasswordEncoder

    @Test
    fun `when delegated encoder returns a value`() {
        val underTest = BcryptPasswordHasher(passwordEncoder)

        every { passwordEncoder.encode("secret") } returns "encoded-secret"

        assertEquals("encoded-secret", underTest.hash("secret"))
    }

    @Test
    fun `when delegated encoder returns null`() {
        val underTest = BcryptPasswordHasher(passwordEncoder)

        every { passwordEncoder.encode("secret") } returns null

        val exception = assertThrows(CredentialEncodingException::class.java) {
            underTest.hash("secret")
        }

        assertEquals(
            "Unable to encode credential using BcryptPasswordHasher",
            exception.message
        )
    }

    private val bcrypt = BcryptPasswordHasher(BCryptPasswordEncoder(4))

    // 36 two-byte characters are 72 bytes
    @Test
    fun `a password of 72 bytes is hashed, multi-byte characters included`() {
        listOf("a".repeat(72), "é".repeat(36)).forEach {
            assertTrue(bcrypt.matches(it, bcrypt.hash(it)))
        }
    }

    @Test
    fun `a password of 73 bytes is refused by the policy, and not named`() {
        listOf("a".repeat(73), "é".repeat(36) + "a").forEach {
            val refusal = assertThrows(PasswordPolicyViolation::class.java) { bcrypt.hash(it) }

            assertFalse(refusal.message!!.contains(it.take(4)))
        }
    }
}
