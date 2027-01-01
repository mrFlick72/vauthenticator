package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.anExample
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.answer
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.browserRequest
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.example
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.mock.http.client.MockClientHttpRequest
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.web.context.request.RequestContextHolder

private const val JANE = "jane@example.com"
private const val PASSWORD = "Jane_Passw0rd!"

class RestClientPasswordCheckerTest {

    private val identityServer = IdentityServerMock()
    private val uut = RestClientPasswordChecker(identityServer.client)
    private val clientAppId = ClientAppId("a-client-app")

    @BeforeEach
    fun setUp() = browserRequest()

    @AfterEach
    fun tearDown() = RequestContextHolder.resetRequestAttributes()

    @Test
    fun `a proven password comes with the account`() {
        identityServer.expect("password-check", "password-check-request", anExample("password-check-proven"))

        val check = uut.check(JANE, PASSWORD, clientAppId) as PasswordCheck.Proven

        assertThat(check.account.username).isEqualTo(JANE)
        assertThat(check.account.groups).containsExactly("staff")
        identityServer.verify()
    }

    @ParameterizedTest
    @CsvSource(
        "password-check-refused, BAD_CREDENTIALS",
        "password-check-refused-locked, LOCKED",
        "password-check-refused-disabled, DISABLED",
        "password-check-refused-account-expired, ACCOUNT_EXPIRED",
        "password-check-refused-credentials-expired, CREDENTIALS_EXPIRED"
    )
    fun `a refusal comes with its reason`(answer: String, reason: RefusalReason) {
        identityServer.expect("password-check", "password-check-request", anExample(answer))

        assertThat(uut.check(JANE, PASSWORD, clientAppId)).isEqualTo(PasswordCheck.Refused(reason))
    }

    @Test
    fun `no client app and no request are said as the contract wants them`() {
        RequestContextHolder.resetRequestAttributes()
        identityServer.answers("password-check") { request ->
            content().json("""{"username":"$JANE","password":"$PASSWORD","context":{"ipAddress":""}}""", JsonCompareMode.STRICT)
                .match(request as MockClientHttpRequest)
            anExample("password-check-refused").createResponse(request)
        }

        assertThat(uut.check(JANE, PASSWORD, null)).isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
    }

    // half an emoji: hashed as a question mark, here and there
    @Test
    fun `a password that is not proper text is sent all the same`() {
        identityServer.answers("password-check", anExample("password-check-refused"))

        assertThat(uut.check(JANE, "\uD83D", clientAppId)).isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
    }

    @ParameterizedTest
    @ValueSource(ints = [204, 400, 401, 403, 404, 422, 500])
    fun `anything that is not an answer is an outage, and is asked once`(status: Int) {
        identityServer.answers("password-check", answer(status, example("password-check-refused")))

        assertOutage()
        identityServer.verify()
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["{}", "{\"outcome\":\"PROVEN\"}", "{\"outcome\":\"PROVEN\",\"account\":null}",
            "{\"outcome\":\"REFUSED\"}", "{\"outcome\":\"REFUSED\",\"reason\":\"SOMETHING_NEW\"}",
            "{\"outcome\":\"SOMETHING_NEW\",\"reason\":\"LOCKED\"}", "{\"reason\":\"LOCKED\"}"]
    )
    fun `an answer that does not say whether the password is right is an outage`(body: String) {
        identityServer.answers("password-check", answer(200, body))

        assertOutage()
    }

    private fun assertOutage() {
        assertThatThrownBy { uut.check(JANE, PASSWORD, clientAppId) }
            .isInstanceOf(IdentityServerUnavailableException::class.java)
            .satisfies({ assertThat(it.stackTraceToString()).doesNotContain(JANE, PASSWORD) })
    }
}
