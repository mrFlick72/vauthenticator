package com.vauthenticator.server.communication

import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.communication.domain.CommunicationKind
import com.vauthenticator.server.communication.domain.CommunicationRequest
import com.vauthenticator.server.communication.domain.CommunicationRequestEMailSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSmsSender
import com.vauthenticator.server.communication.domain.EMailType
import com.vauthenticator.server.communication.domain.SmsType
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class CommunicationRequestSendersTest {

    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val sent = mutableListOf<CommunicationRequest>()
    private val sender = CommunicationRequestSender { sent.add(it) }

    private val account = anAccount().copy(
        username = "jane.doe@example.com",
        email = "jane.doe@example.com",
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        birthDate = Date.isoDateFor("1990-01-01"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = UserLocale(Locale.ITALIAN)
    )

    @Test
    fun `an email is requested with every account value the templates had, to the account's address`() {
        CommunicationRequestEMailSender(EMailType.WELCOME, sender, clock, { "request-1" }).sendFor(account, emptyMap())

        assertThat(sent.single()).isEqualTo(
            CommunicationRequest(
                id = "request-1",
                kind = CommunicationKind.EMAIL,
                type = "WELCOME",
                destination = "jane.doe@example.com",
                locale = "it",
                placeholders = mapOf(
                    "enabled" to true,
                    "username" to "jane.doe@example.com",
                    "authorities" to setOf("ROLE_USER"),
                    "email" to "jane.doe@example.com",
                    "firstName" to "Jane",
                    "lastName" to "Doe",
                    "birthDate" to "1990-01-01",
                    "phone" to "+39 333 1234567"
                ),
                validUntil = null
            )
        )
    }

    @Test
    fun `a request with a lifetime is valid until it runs out`() {
        CommunicationRequestEMailSender(EMailType.RESET_PASSWORD, sender, clock, { "request-1" }, Duration.ofMinutes(15))
            .sendFor(account, mapOf("resetPasswordLink" to "https://auth/reset-password/t"))

        assertThat(sent.single().validUntil).isEqualTo(now.plus(Duration.ofMinutes(15)))
        assertThat(sent.single().placeholders["resetPasswordLink"]).isEqualTo("https://auth/reset-password/t")
    }

    @Test
    fun `an MFA email goes to the MFA channel, which is also its email placeholder`() {
        CommunicationRequestEMailSender(EMailType.MFA, sender, clock, { "request-1" }, Duration.ofSeconds(600))
            .sendFor(account, mapOf("email" to "other@example.com", "mfaCode" to "123456"))

        val request = sent.single()
        assertThat(request.destination).isEqualTo("other@example.com")
        assertThat(request.placeholders["email"]).isEqualTo("other@example.com")
        assertThat(request.placeholders["mfaCode"]).isEqualTo("123456")
        assertThat(request.validUntil).isEqualTo(now.plusSeconds(600))
    }

    @Test
    fun `an MFA sms goes to the MFA channel`() {
        CommunicationRequestSmsSender(SmsType.MFA, sender, clock, { "request-1" }, Duration.ofSeconds(600))
            .sendFor(account, mapOf("phone" to "+39 340 7654321", "mfaCode" to "123456"))

        val request = sent.single()
        assertThat(request.kind).isEqualTo(CommunicationKind.SMS)
        assertThat(request.type).isEqualTo("MFA")
        assertThat(request.destination).isEqualTo("+39 340 7654321")
    }

    @Test
    fun `an account without optional values sends them empty, as the templates had them`() {
        CommunicationRequestEMailSender(EMailType.WELCOME, sender, clock, { "request-1" })
            .sendFor(anAccount().copy(birthDate = null, phone = null, locale = null), emptyMap())

        val request = sent.single()
        assertThat(request.placeholders["birthDate"]).isEqualTo("")
        assertThat(request.placeholders["phone"]).isEqualTo("")
        assertThat(request.locale).isNull()
    }
}
