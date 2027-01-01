package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.anExample
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.answer
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.browserRequest
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.AccountRegistrationException
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.PasswordPolicyViolation
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.springframework.test.web.client.ResponseCreator
import org.springframework.web.context.request.RequestContextHolder
import kotlin.reflect.KClass

private const val PASSWORD_POLICY = "refusal-password-policy"
private const val ACCOUNT_EXISTS = "refusal-account-exists"
private const val INVALID_TICKET = "refusal-invalid-ticket"
private const val ACCOUNT_NOT_FOUND = "refusal-account-not-found"

class RestClientAccountFlowsTest {

    private class Operation(
        val path: String,
        val request: String,
        val done: Int,
        val refusals: Map<String, KClass<out RuntimeException>>,
        val ask: AccountFlows.() -> Unit
    )

    private val john = NewAccount(
        email = "john@example.com", password = "John_Passw0rd!", firstName = "John", lastName = "Doe",
        birthDate = "1985-11-02", phone = "+39 333 7654321", locale = "en-GB"
    )
    private val newPassword = "Jane_N3w_Passw0rd!"

    private val operations = listOf(
        Operation(
            "signup", "signup-request", 201,
            mapOf(PASSWORD_POLICY to PasswordPolicyViolation::class, ACCOUNT_EXISTS to AccountRegistrationException::class)
        ) { signUp(john, ClientAppId("a-client-app")) },
        Operation("reset-password-challenge", "reset-password-challenge-request", 204, emptyMap()) {
            issueResetPasswordChallenge("jane@example.com")
        },
        Operation(
            "password-reset", "password-reset-request", 204,
            mapOf(
                PASSWORD_POLICY to PasswordPolicyViolation::class,
                INVALID_TICKET to InvalidTicketException::class,
                ACCOUNT_NOT_FOUND to AccountNotFoundException::class
            )
        ) { resetPassword("a-reset-password-ticket", newPassword) },
        Operation(
            "email-verification", "email-verification-request", 204,
            mapOf(INVALID_TICKET to InvalidTicketException::class)
        ) { verifyEmail("an-email-verification-ticket") },
        Operation(
            "mandatory-password-change", "mandatory-password-change-request", 204,
            mapOf(
                PASSWORD_POLICY to PasswordPolicyViolation::class, ACCOUNT_NOT_FOUND to AccountNotFoundException::class
            )
        ) { completeMandatoryPasswordChange("jane@example.com", newPassword) }
    )

    @BeforeEach
    fun setUp() = browserRequest()

    @AfterEach
    fun tearDown() = RequestContextHolder.resetRequestAttributes()

    @TestFactory
    fun `each operation asks as the contract says, once`() = operations.map { operation ->
        dynamicTest(operation.path) {
            val identityServer = IdentityServerMock()
            identityServer.expect(operation.path, operation.request, answer(operation.done, ""))

            operation.ask(RestClientAccountFlows(identityServer.client))

            identityServer.verify()
        }
    }

    @TestFactory
    fun `a refusal the operation can have is its domain exception, any other an outage`() =
        operations.flatMap { operation ->
            listOf(PASSWORD_POLICY, ACCOUNT_EXISTS, INVALID_TICKET, ACCOUNT_NOT_FOUND).map { refusal ->
                val expected = operation.refusals[refusal] ?: IdentityServerUnavailableException::class
                test(operation, refusal, expected) { anExample(refusal, 422) }
            }
        }

    @TestFactory
    fun `anything that is not an answer is an outage`() = operations.flatMap { operation ->
        val statuses = listOf(200, 201, 204, 302, 400, 401, 403, 404, 500) - operation.done
        statuses.map { test(operation, "$it", IdentityServerUnavailableException::class) { answer(it, "") } } +
                listOf("", "{}", "not json", """{"reason":"SOMETHING_NEW"}""", """{"reason":null}""").map {
                    test(operation, "422 $it", IdentityServerUnavailableException::class) { answer(422, it) }
                }
    }

    private fun test(
        operation: Operation, name: String, expected: KClass<out RuntimeException>,
        answer: () -> ResponseCreator
    ): DynamicTest = dynamicTest("${operation.path}: $name") {
        val identityServer = IdentityServerMock()
        identityServer.answers(operation.path, answer())

        assertThatThrownBy { operation.ask(RestClientAccountFlows(identityServer.client)) }
            .isExactlyInstanceOf(expected.java)
            .satisfies({
                assertThat(it.stackTraceToString())
                    .doesNotContain("example.com", "Passw0rd", "a-reset-password-ticket", "an-email-verification-ticket")
            })
        identityServer.verify()
    }
}
