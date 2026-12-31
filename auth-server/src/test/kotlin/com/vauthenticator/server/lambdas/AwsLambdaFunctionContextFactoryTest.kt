package com.vauthenticator.server.lambdas

import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.platform.extensions.toSha256
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JwtEncodingContextFixture.newContext
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.*

@ExtendWith(MockKExtension::class)
class AwsLambdaFunctionContextFactoryTest {

    @MockK
    lateinit var accountHolders: AccountHolders

    @Test
    fun `happy path`() {
        val anAccountHolder = anAccountHolder()
        every { accountHolders.find(EMAIL) } returns anAccountHolder
        val uut = AwsLambdaFunctionContextFactory(accountHolders)

        val emptyMap = emptyMap<String, Any>()
        val expected = LambdaFunctionContext(
            mapOf(
                "user" to mapOf(
                    "sub" to anAccountHolder.email.toSha256(),
                    "email" to anAccountHolder.email,
                    "first_name" to anAccountHolder.firstName,
                    "last_name" to anAccountHolder.lastName,
                    "phone" to "",
                    "birth_date" to "",
                    "email_verified" to false,
                    "roles" to emptySet<String>()

                ),
                "general_context_claims" to mapOf(
                    "client_id" to "client_id",
                    "grant_flow" to "authorization_code",
                    "authorized_scope" to  emptySet<String>()
                ),
                "access_token_claims" to emptyMap,
                "id_token_claims" to emptyMap
            )
        )
        val actual = uut.newLambdaFunctionContext(newContext)

        assertEquals(expected, actual)
    }

    @Test
    fun `the user of the context carries what the account holder gave`() {
        every { accountHolders.find(EMAIL) } returns anAccountHolder().copy(
            birthDate = "1990-12-11",
            phone = "+39 333 1234567",
            emailVerified = true,
            authorities = setOf("A_ROLE")
        )
        val uut = AwsLambdaFunctionContextFactory(accountHolders)

        val user = uut.newLambdaFunctionContext(newContext).content["user"] as Map<*, *>

        assertEquals("1990-12-11", user["birth_date"])
        assertEquals("+39 333 1234567", user["phone"])
        assertEquals(true, user["email_verified"])
        assertEquals(setOf("A_ROLE"), user["roles"])
    }
}
