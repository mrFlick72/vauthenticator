package com.vauthenticator.server.role.adapter.token

import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JwtEncodingContextFixture
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
@ExtendWith(MockKExtension::class)
class GroupTokenEnhancerTest {

    @MockK
    lateinit var accountHolders: AccountHolders

    @Test
    fun `when the groups are put in an access token claims`() {
        val uut = GroupTokenEnhancer("access_token", "groups", accountHolders)
        val context = JwtEncodingContextFixture.newContext

        every { accountHolders.find(EMAIL) } returns anAccountHolder().copy(groups = setOf("A_GROUP"))

        uut.customize(context)

        verify { accountHolders.find(EMAIL) }

        val expected = setOf("A_GROUP")
        val actual = context.claims.build().claims["groups"]

        assertEquals(expected, actual)
    }


    @Test
    fun `when the groups are put in an id token claims`() {
        val uut = GroupTokenEnhancer("id_token", "groups", accountHolders)
        val context = JwtEncodingContextFixture.newIdTokenContext

        every { accountHolders.find(EMAIL) } returns anAccountHolder().copy(groups = setOf("A_GROUP"))

        uut.customize(context)

        verify { accountHolders.find(EMAIL) }

        val expected = setOf("A_GROUP")
        val actual = context.claims.build().claims["groups"]

        assertEquals(expected, actual)
    }

    @Test
    fun `when token is access token but authorization is null then the groups claims will be not added`() {
        val uut = GroupTokenEnhancer("access_token", "groups", accountHolders)
        val context = JwtEncodingContextFixture.newContextWithoutAuthorization

        uut.customize(context)

        verify(exactly = 0) { accountHolders.find(any()) }
        assertThrows(IllegalArgumentException::class.java) { context.claims.build().claims["groups"] }
    }

    @Test
    fun `when the groups are not put in any token since that the principal is a client credential principal`() {
        val uut = GroupTokenEnhancer("id_token", "groups", accountHolders)
        val context = JwtEncodingContextFixture.newClientCredentialsContext

        uut.customize(context)

        assertThrows(IllegalArgumentException::class.java, {
            context.claims.build().claims["groups"] as List<*>
        }, "claims cannot be empty")
    }
}
