package com.vauthenticator.communication

import com.icegreen.greenmail.junit5.GreenMailExtension
import com.icegreen.greenmail.util.ServerSetupTest
import com.sun.net.httpserver.HttpServer
import com.vauthenticator.communication.domain.welcome.AccountReader
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The whole server: an event published on the authorization server's or the identity server's events Channel comes out
 * as an email rendered from the Default Template the Tenant Setup saved.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.kafka.bootstrap-servers=\${spring.embedded.kafka.brokers}",
        "management.server.port=0",
        "management.endpoints.web.exposure.include=tenant-setup,health",
        "spring.mail.host=127.0.0.1",
        "spring.mail.port=3025",
        "no-reply.email.from=no-reply@example.com",
        "no-reply.email.mfaEMailSubject=your code",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks",
        "document.engine=file-system",
        "communication.cors.allowed-origins=http://management.example.com",
        "no-reply.email.welcomeEMailSubject=welcome",
        "spring.security.oauth2.client.registration.vauthenticator.client-secret=secret"
    ]
)
@EmbeddedKafka(partitions = 1)
class CommunicationServerApplicationTest {

    companion object {
        @TempDir
        @JvmStatic
        lateinit var storage: Path

        init {
            // the SNS client needs a region to be built; nothing is sent to SNS here
            System.setProperty("aws.region", "eu-central-1")
        }

        /** The requests each server received, as `METHOD path`. */
        private val authorizationServerCalls = CopyOnWriteArrayList<String>()
        private val identityServerCalls = CopyOnWriteArrayList<String>()

        private val authorizationServer = stubServer(
            authorizationServerCalls, """{"access_token":"a-token","token_type":"Bearer","expires_in":300}"""
        )
        private val identityServer = stubServer(identityServerCalls, """{"email":"jane.doe@example.com"}""")

        private fun stubServer(calls: MutableList<String>, json: String): HttpServer =
            HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
                createContext("/") { exchange ->
                    calls.add("${exchange.requestMethod} ${exchange.requestURI.path}")
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, json.toByteArray().size.toLong())
                    exchange.responseBody.use { it.write(json.toByteArray()) }
                }
                start()
            }

        private fun HttpServer.url() = "http://127.0.0.1:${address.port}"

        @JvmStatic
        @AfterAll
        fun stopServers() {
            authorizationServer.stop(0)
            identityServer.stop(0)
        }

        @JvmStatic
        @DynamicPropertySource
        fun documents(registry: DynamicPropertyRegistry) {
            registry.add("document.fs-base-path") { storage.toString() }
            registry.add("communication.authorization-server.base-url") { authorizationServer.url() }
            registry.add("communication.identity-server.base-url") { identityServer.url() }
            registry.add("spring.security.oauth2.client.provider.vauthenticator.token-uri") {
                "${authorizationServer.url()}/oauth2/token"
            }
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
    lateinit var accountReader: AccountReader

    private val http = HttpClient.newHttpClient()

    private fun post(port: Int, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).POST(HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString()
    )

    private fun get(port: Int, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).GET().build(),
        HttpResponse.BodyHandlers.ofString()
    )

    @Test
    fun `an MFA challenge on an email device is delivered as an email to its MFA Channel`() {
        assertThat(post(managementPort, "/actuator/tenant-setup").statusCode()).isEqualTo(204)

        kafkaTemplate.send(
            "authorization-server-events", "event-1",
            """{"id":"event-1","type":"MfaChallengeIssued","occurredAt":"${Instant.now()}","principal":"jane.doe@example.com",
               "data":{"account":{"username":"jane.doe@example.com","email":"jane.doe@example.com","firstName":"Jane","lastName":"Doe",
                                  "enabled":true,"authorities":["ROLE_USER"]},
                       "mfaMethod":"EMAIL_MFA_METHOD","mfaChannel":"jane@example.com","validUntil":"${Instant.now().plusSeconds(300)}"},
               "secret":{"mfaCode":"123456"}}"""
        ).get()

        assertThat(greenMail.waitForIncomingEmail(20_000, 1)).isTrue()
        val mail = greenMail.receivedMessages.single()
        assertThat(mail.allRecipients.single().toString()).isEqualTo("jane@example.com")
        assertThat(mail.subject).isEqualTo("your code")
        assertThat(mail.content.toString()).contains("Hi Jane Doe your mfa code is 123456")
    }

    @Test
    fun `an account signing up on the identity server's Channel is sent a welcome email`() {
        assertThat(post(managementPort, "/actuator/tenant-setup").statusCode()).isEqualTo(204)
        val example = Files.readString(Path.of("../identity-server/src/test/resources/identity-server-events/account-signed-up.json"))

        kafkaTemplate.send("identity-server-events", "1f3e6c2a-8d4b-4f0e-9c7a-2b5d8e1f4a60", example).get()

        assertThat(greenMail.waitForIncomingEmail(20_000, 1)).isTrue()
        val mail = greenMail.receivedMessages.single()
        assertThat(mail.allRecipients.single().toString()).isEqualTo("jane.doe@example.com")
        assertThat(mail.subject).isEqualTo("welcome")
    }

    @Test
    fun `the Welcome Resend reads the account from the identity server's address`() {
        assertThat(accountReader.accountFor("jane.doe@example.com")).containsEntry("email", "jane.doe@example.com")

        assertThat(identityServerCalls).containsExactly("GET /api/admin/accounts/jane.doe@example.com/email")
        assertThat(authorizationServerCalls).containsExactly("POST /oauth2/token")
    }

    @Test
    fun `the tenant setup is reachable only on the management port`() {
        assertThat(post(apiPort, "/actuator/tenant-setup").statusCode()).isEqualTo(404)
    }

    private fun preflight(origin: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort/api/email-template"))
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "PUT")
            .header("Access-Control-Request-Headers", "authorization,content-type")
            .build(),
        HttpResponse.BodyHandlers.ofString()
    )

    @Test
    fun `the management UI's origin may call the template API from the browser`() {
        val response = preflight("http://management.example.com")

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://management.example.com")
        assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true")
    }

    @Test
    fun `any other origin may not`() {
        val response = preflight("http://evil.example.com")

        assertThat(response.statusCode()).isEqualTo(403)
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty()
    }

    @Test
    fun `the template API refuses a caller without a bearer token`() {
        assertThat(get(apiPort, "/api/email-template/MFA").statusCode()).isEqualTo(401)
    }
}
