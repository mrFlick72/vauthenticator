package com.vauthenticator.communication

import com.icegreen.greenmail.junit5.GreenMailExtension
import com.icegreen.greenmail.util.ServerSetupTest
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Instant
import java.util.*
import java.util.concurrent.TimeUnit

private const val EMAIL = "jane.doe@example.com"
private const val PHONE = "+390123456789"
private const val MFA_CODE = "987654"

/** The whole server: what a collector would receive for the messages it sends. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.kafka.bootstrap-servers=\${spring.embedded.kafka.brokers}",
        "management.server.port=0",
        "management.endpoints.web.exposure.include=tenant-setup,health",
        "spring.mail.host=127.0.0.1",
        "spring.mail.port=3025",
        "no-reply.email.from=no-reply@example.com",
        "document.engine=file-system",
        "spring.security.oauth2.client.registration.vauthenticator.client-secret=secret"
    ]
)
@EmbeddedKafka(partitions = 1)
@DirtiesContext
class TelemetryTest {

    @TestConfiguration
    class ACollector {
        @Bean
        fun spansInMemory(): InMemorySpanExporter = InMemorySpanExporter.create()
    }

    companion object {
        @TempDir
        @JvmStatic
        lateinit var storage: Path

        private val key = RSAKeyGenerator(2048).keyID("a-key").generate()

        /** The authorization server (its keys, tokens and accounts) and, on any other path, AWS SNS. */
        private val others = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/oauth2/jwks") { it.answer(JWKSet(key.toPublicJWK()).toString()) }
            createContext("/oauth2/token") {
                it.answer("""{"access_token":"a-token","token_type":"Bearer","expires_in":300}""")
            }
            createContext("/api/admin/accounts/") {
                it.answer("""{"email":"$EMAIL","firstName":"Jane","lastName":"Doe","enabled":true,"authorities":["ROLE_USER"]}""")
            }
            createContext("/") {
                it.answer(
                    "<PublishResponse><PublishResult><MessageId>1</MessageId></PublishResult></PublishResponse>", "text/xml"
                )
            }
            start()
        }

        init {
            System.setProperty("aws.region", "eu-central-1")
            System.setProperty("aws.accessKeyId", "id")
            System.setProperty("aws.secretAccessKey", "key")
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            others.stop(0)
            System.clearProperty("aws.accessKeyId")
            System.clearProperty("aws.secretAccessKey")
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            val address = "http://127.0.0.1:${others.address.port}"
            registry.add("document.fs-base-path") { storage.toString() }
            registry.add("aws.sns.endpointOverride") { address }
            registry.add("communication.authorization-server.base-url") { address }
            registry.add("spring.security.oauth2.client.provider.vauthenticator.token-uri") { "$address/oauth2/token" }
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { "$address/oauth2/jwks" }
        }

        private fun HttpExchange.answer(body: String, type: String = "application/json") {
            requestBody.readAllBytes()
            responseHeaders.add("Content-Type", type)
            sendResponseHeaders(200, body.length.toLong())
            responseBody.use { it.write(body.toByteArray()) }
        }
    }

    @RegisterExtension
    val greenMail: GreenMailExtension = GreenMailExtension(ServerSetupTest.SMTP).withPerMethodLifecycle(true)

    @LocalServerPort
    var apiPort: Int = 0

    @LocalManagementPort
    var managementPort: Int = 0

    @Autowired
    lateinit var kafkaTemplate: KafkaTemplate<String, String>

    @Autowired
    lateinit var exporter: InMemorySpanExporter

    @Autowired
    lateinit var tracerProvider: SdkTracerProvider

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUpTheTenant() {
        exportedSpans() // the spans of the startup, or of the test before
        exporter.reset()
        val setUp = HttpRequest.newBuilder(URI("http://127.0.0.1:$managementPort/actuator/tenant-setup"))
            .POST(HttpRequest.BodyPublishers.noBody()).build()
        assertThat(http.send(setUp, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(204)
        assertThat(exportedSpans()).isEmpty() // the actuator leaves no spans, on its own port too
    }

    @Test
    fun `a Welcome Resend is one trace, from the request to the email, that never says whose it is`() {
        val resend = HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort/api/sign-up/welcome"))
            .header("Authorization", "Bearer ${aToken()}").header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString("""{"email":"$EMAIL"}""")).build()
        assertThat(http.send(resend, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(204)

        eventually {
            val spans = exportedSpans()
            assertThat(spans.map { it.name }).contains("http put /api/sign-up/welcome", "smtp send")
            assertThat(spans.outgoing().mapNotNull { it.tag("uri") }).contains("/api/admin/accounts/{email}/email", "/oauth2/token")
            assertThat(spans.map { it.traceId }.distinct()).hasSize(1)
            assertThat(spans.toString()).doesNotContain(EMAIL)
        }
    }

    @Test
    fun `an SMS belongs to the trace of its event, without the phone number or the code`() {
        kafkaTemplate.send(
            "authorization-server-events", "event-1",
            """{"id":"event-1","type":"MfaChallengeIssued","occurredAt":"${Instant.now()}","principal":"$EMAIL",
               "data":{"account":{"username":"$EMAIL","email":"$EMAIL","firstName":"Jane","lastName":"Doe",
                                  "enabled":true,"authorities":["ROLE_USER"]},
                       "mfaMethod":"SMS_MFA_METHOD","mfaChannel":"$PHONE","validUntil":"${Instant.now().plusSeconds(300)}"},
               "secret":{"mfaCode":"$MFA_CODE"}}"""
        ).get()

        eventually {
            val spans = exportedSpans()
            assertThat(spans.map { it.name }).contains(
                "authorization-server-events send", "authorization-server-events process", "Sns Publish"
            )
            assertThat(spans.map { it.traceId }.distinct()).hasSize(1)
            assertThat(spans.toString()).doesNotContain(EMAIL, PHONE, MFA_CODE)
        }
    }

    private fun aToken() = SignedJWT(
        JWSHeader.Builder(JWSAlgorithm.RS256).keyID("a-key").build(),
        JWTClaimsSet.Builder().subject("a-client").claim("scope", listOf("admin:welcome"))
            .expirationTime(Date.from(Instant.now().plusSeconds(60))).build()
    ).apply { sign(RSASSASigner(key)) }.serialize()

    private fun exportedSpans(): List<SpanData> {
        tracerProvider.forceFlush().join(10, TimeUnit.SECONDS)
        return exporter.finishedSpanItems
    }

    private fun List<SpanData>.outgoing() = filter { it.kind == SpanKind.CLIENT }

    private fun SpanData.tag(name: String) = attributes.asMap().entries.find { it.key.key == name }?.value?.toString()

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.currentTimeMillis() + 15_000
        while (true) {
            try {
                return assertion()
            } catch (e: AssertionError) {
                if (System.currentTimeMillis() > deadline) throw e
                Thread.sleep(100)
            }
        }
    }
}
