package com.vauthenticator.communication.welcome

import com.vauthenticator.communication.welcome.adapter.RestClientAccountReader
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient

class RestClientAccountReaderTest {

    private val builder = RestClient.builder().baseUrl("http://auth-server")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val uut = RestClientAccountReader(builder.build())

    @Test
    fun `the account holder's values are kept, named as the events name them`() {
        server.expect(requestTo("http://auth-server/api/admin/accounts/jane%40example.com/email"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(
                withSuccess(
                    """{"accountLocked":false,"enabled":true,"email":"jane@example.com","authorities":["ROLE_USER"],
                       "mandatoryAction":"NO_ACTION","lockedUntil":null,"firstName":"Jane","lastName":"Doe",
                       "birthDate":"1990-01-01","phone":null,"locale":"it-IT"}""",
                    MediaType.APPLICATION_JSON
                )
            )

        assertThat(uut.accountFor("jane@example.com")).isEqualTo(
            mapOf(
                "email" to "jane@example.com",
                "firstName" to "Jane",
                "lastName" to "Doe",
                "birthDate" to "1990-01-01",
                "locale" to "it-IT",
                "enabled" to true,
                "authorities" to listOf("ROLE_USER"),
                "username" to "jane@example.com"
            )
        )
        server.verify()
    }

    @Test
    fun `the authorization server's empty answer for an unknown email is no account`() {
        server.expect(requestTo("http://auth-server/api/admin/accounts/nobody%40example.com/email"))
            .andRespond(withSuccess())

        assertThat(uut.accountFor("nobody@example.com")).isNull()
    }
}
