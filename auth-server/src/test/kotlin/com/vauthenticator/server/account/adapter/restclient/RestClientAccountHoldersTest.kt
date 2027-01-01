package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.anExample
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.answer
import com.vauthenticator.server.account.adapter.restclient.IdentityServerMock.Companion.example
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.keys.domain.KeyNotFoundException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.io.IOException

private const val JANE = "jane@example.com"

class RestClientAccountHoldersTest {

    private val identityServer = IdentityServerMock()
    private val uut = RestClientAccountHolders(identityServer.client)
    private val json = ObjectMapper()

    private val jane = AccountHolder(
        username = JANE,
        email = JANE,
        emailVerified = true,
        firstName = "Jane",
        lastName = "Doe",
        birthDate = "1990-05-14",
        phone = "+39 333 1234567",
        locale = "it-IT",
        authorities = setOf("ROLE_USER"),
        groups = setOf("staff"),
        enabled = true,
        accountNonLocked = true,
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )

    @Test
    fun `an account is found`() {
        identityServer.expect("account-lookup", "account-lookup-request", anExample("account-lookup-found"))

        assertThat(uut.find(JANE)).isEqualTo(jane)
        identityServer.verify()
    }

    @Test
    fun `a pending password change is told, and what the account was not given is null`() {
        identityServer.expect("account-lookup", "account-lookup-request", anExample("account-lookup-pending-password-change"))

        assertThat(uut.find(JANE)).isEqualTo(
            jane.copy(
                birthDate = null, phone = null, locale = null, mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
            )
        )
    }

    @Test
    fun `a locked account is found too`() {
        identityServer.answers("account-lookup", accountWith { put("accountNonLocked", false) })

        assertThat(uut.find(JANE)).isEqualTo(jane.copy(accountNonLocked = false))
    }

    @Test
    fun `only the answer that says so is an unknown account`() {
        identityServer.answers("account-lookup", anExample("account-lookup-unknown"))

        assertThat(uut.find(JANE)).isNull()
    }

    @ParameterizedTest
    @ValueSource(ints = [201, 204, 302, 307, 400, 401, 403, 404, 422, 500, 502, 503])
    fun `anything that is not an answer is an outage`(status: Int) {
        identityServer.answers("account-lookup", answer(status, example("account-lookup-unknown")))

        assertOutage("account-lookup", "$status")
        identityServer.verify()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "null", "{}", "[]", "not json", "{\"account\":", "{\"account\":\"$JANE\"}", "{\"account\":{}}"])
    fun `an answer that cannot be read is an outage`(body: String) {
        identityServer.answers("account-lookup", answer(200, body))

        assertOutage("account-lookup")
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["username", "email", "emailVerified", "firstName", "lastName", "authorities", "groups", "enabled",
            "accountNonLocked", "mandatoryAction"]
    )
    fun `an account with something missing is an outage`(field: String) {
        identityServer.answers("account-lookup", accountWith { remove(field) })

        assertOutage(field)
    }

    @Test
    fun `an account with a value of another kind is an outage`() {
        listOf<ObjectNode.() -> Unit>(
            { put("mandatoryAction", "SOMETHING_NEW") },
            { put("enabled", "true") },
            { put("groups", "staff") },
            { putArray("authorities").add(1) },
            { put("phone", 1) }
        ).forEach { change ->
            val another = IdentityServerMock().apply { answers("account-lookup", accountWith(change)) }

            assertThatThrownBy { RestClientAccountHolders(another.client).find(JANE) }
                .isInstanceOf(IdentityServerUnavailableException::class.java)
        }
    }

    @Test
    fun `no connection is an outage`() {
        identityServer.answers("account-lookup", withException(IOException("refused")))

        assertOutage("account-lookup")
    }

    @Test
    fun `no internal token is an outage`() {
        identityServer.noTokenFor(KeyNotFoundException("no key"))

        assertOutage("account-lookup")
    }

    // logs and traces show these messages
    private fun assertOutage(vararg told: String) {
        assertThatThrownBy { uut.find(JANE) }
            .isInstanceOf(IdentityServerUnavailableException::class.java)
            .hasMessageContainingAll(*told)
            .satisfies({ assertThat(it.stackTraceToString()).doesNotContain(JANE, "Jane", "an-internal-token") })
    }

    private fun accountWith(change: ObjectNode.() -> Unit) =
        (json.readTree(example("account-lookup-found")) as ObjectNode)
            .apply { (get("account") as ObjectNode).change() }
            .let { answer(200, it.toString()) }
}
