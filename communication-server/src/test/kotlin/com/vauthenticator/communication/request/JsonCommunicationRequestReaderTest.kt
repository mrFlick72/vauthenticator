package com.vauthenticator.communication.request

import com.vauthenticator.communication.request.adapter.JsonCommunicationRequestReader
import com.vauthenticator.communication.request.domain.EMailRequest
import com.vauthenticator.communication.request.domain.InvalidCommunicationRequestException
import com.vauthenticator.communication.request.domain.SmsRequest
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant

class JsonCommunicationRequestReaderTest {

    private val uut = JsonCommunicationRequestReader()

    private fun fixture(name: String) =
        String(javaClass.getResourceAsStream("/communication-requests/$name")!!.readAllBytes())

    @Test
    fun `an email request is read from the contract fixture`() {
        val request = uut.read(fixture("email-reset-password.json"))

        assertThat(request).isEqualTo(
            EMailRequest(
                id = "0b7c2f1e-6a51-4a7e-9a43-6f1c8a2d9e10",
                emailType = EMailType.RESET_PASSWORD,
                destination = "jane.doe@example.com",
                locale = null,
                placeholders = mapOf(
                    "enabled" to true,
                    "username" to "jane.doe@example.com",
                    "authorities" to listOf("ROLE_USER"),
                    "email" to "jane.doe@example.com",
                    "firstName" to "Jane",
                    "lastName" to "Doe",
                    "birthDate" to "1990-01-01",
                    "phone" to "+39 333 1234567",
                    "resetPasswordLink" to "https://auth.example.com/reset-password/a-ticket"
                ),
                validUntil = Instant.parse("2026-12-05T10:15:30Z")
            )
        )
    }

    @Test
    fun `an sms request is read from the contract fixture`() {
        val request = uut.read(fixture("sms-mfa.json"))

        assertThat(request).isInstanceOf(SmsRequest::class.java)
        request as SmsRequest
        assertThat(request.smsType).isEqualTo(SmsType.MFA)
        assertThat(request.destination).isEqualTo("+39 333 1234567")
        assertThat(request.locale).isNull()
        assertThat(request.placeholders["mfaCode"]).isEqualTo("123456")
    }

    @Test
    fun `a locale is accepted and kept`() {
        val request = uut.read("""{"id":"1","kind":"EMAIL","type":"WELCOME","destination":"jane@example.com","locale":"it"}""")

        assertThat(request.locale).isEqualTo("it")
    }

    @Test
    fun `a welcome request needs no placeholders and no deadline`() {
        val request = uut.read("""{"id":"1","kind":"EMAIL","type":"WELCOME","destination":"jane@example.com"}""")

        assertThat(request.placeholders).isEmpty()
        assertThat(request.validUntil).isNull()
    }

    @Test
    fun `placeholders keep their JSON type, so a template can loop over a list`() {
        val request = uut.read(
            """{"id":"1","kind":"EMAIL","type":"WELCOME","destination":"jane@example.com",
               "placeholders":{"enabled":true,"authorities":["ROLE_USER","VAUTHENTICATOR_ADMIN"],"firstName":"Jane"}}"""
        )

        assertThat(request.placeholders).isEqualTo(
            mapOf("enabled" to true, "authorities" to listOf("ROLE_USER", "VAUTHENTICATOR_ADMIN"), "firstName" to "Jane")
        )
    }

    @Test
    fun `fields of a newer contract are ignored`() {
        val request = uut.read(
            """{"id":"1","kind":"EMAIL","type":"WELCOME","destination":"jane@example.com","priority":"high"}"""
        )

        assertThat(request.id).isEqualTo("1")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "not json",
            """{"kind":"EMAIL","type":"WELCOME","destination":"jane@example.com"}""",
            """{"id":"1","kind":"EMAIL","type":"WELCOME","destination":" "}""",
            """{"id":"1","kind":"PIGEON","type":"WELCOME","destination":"jane@example.com"}""",
            """{"id":"1","kind":"EMAIL","type":"NEWSLETTER","destination":"jane@example.com"}""",
            """{"id":"1","kind":"EMAIL","type":"MFA","destination":"jane@example.com","placeholders":{}}""",
            """{"id":"1","kind":"SMS","type":"MFA","destination":"+39333","placeholders":{"mfaCode":" "}}""",
            """{"id":"1","kind":"EMAIL","type":"WELCOME","destination":"jane@example.com","validUntil":"tomorrow"}"""
        ]
    )
    fun `a payload that is not a valid request is rejected`(payload: String) {
        assertThatThrownBy { uut.read(payload) }.isInstanceOf(InvalidCommunicationRequestException::class.java)
    }

    @Test
    fun `a rejection never repeats a placeholder value`() {
        assertThatThrownBy {
            uut.read("""{"id":"1","kind":"SMS","type":"MFA","destination":"+39333","placeholders":{"code":"654321"}}""")
        }.hasMessageNotContaining("654321").hasMessageContaining("mfaCode")
    }
}
