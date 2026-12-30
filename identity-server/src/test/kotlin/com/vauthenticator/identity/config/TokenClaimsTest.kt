package com.vauthenticator.identity.config

import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class TokenClaimsTest {

    @Test
    fun `the client app is the audience`() {
        assertThat(principalWithClaims(mapOf("aud" to "a-client")).clientAppId()).isEqualTo("a-client")
    }

    @Test
    fun `the client app is the first of a list of audiences`() {
        val token = principalWithClaims(mapOf("aud" to listOf("a-client", "another-client")))

        assertThat(token.clientAppId()).isEqualTo("a-client")
    }

    @Test
    fun `a token without an audience names no client app`() {
        listOf(mapOf("scope" to emptyList<String>()), mapOf("aud" to emptyList<String>())).forEach {
            assertThrows(ClientAppIdMissingException::class.java) { principalWithClaims(it).clientAppId() }
        }
    }

    @Test
    fun `the account holder is the one named by user_name`() {
        val token = principalWithClaims(mapOf("sub" to "a-subject", "aud" to "a-client", "user_name" to "a-user"))

        assertThat(token.accountHolder()).isEqualTo("a-user")
    }

    @Test
    fun `a token without user_name names no account holder`() {
        assertThrows(JwtAuthenticationRequiredException::class.java) {
            principalWithClaims(mapOf("sub" to "a-subject", "aud" to "a-client")).accountHolder()
        }
    }

    @Test
    fun `a user_name equal to the first audience names no account holder`() {
        listOf("a-client", listOf("a-client", "another-client")).forEach {
            assertThrows(NotAnAccountHolderException::class.java) {
                principalWithClaims(mapOf("aud" to it, "user_name" to "a-client")).accountHolder()
            }
        }
    }

    @Test
    fun `a user_name equal to a later audience names an account holder`() {
        val token = principalWithClaims(mapOf("aud" to listOf("a-client", "a-user"), "user_name" to "a-user"))

        assertThat(token.accountHolder()).isEqualTo("a-user")
    }
}
