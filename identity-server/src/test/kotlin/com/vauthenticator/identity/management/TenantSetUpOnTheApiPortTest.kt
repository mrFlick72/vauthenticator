package com.vauthenticator.identity.management

import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingMessagePublisher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The actuator has no authentication, so on the API port it has no Tenant Setup and no clean-up, exposed or not. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.endpoints.web.exposure.include=health,tenant-setup,database-clean-up"
    ]
)
@Import(RecordingMessagePublisher::class)
class TenantSetUpOnTheApiPortTest {

    companion object {
        private val port = ServerSocket(0).use { it.localPort }

        @JvmStatic
        @DynamicPropertySource
        fun servers(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
            registry.add("server.port") { port }
            registry.add("management.server.port") { port }
        }
    }

    @LocalServerPort
    var apiPort: Int = 0

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() = JdbcUtils.resetDb()

    private fun status(method: String, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort$path"))
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build(),
        HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    private fun count(table: String) =
        JdbcUtils.jdbcClient.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    @Test
    fun `neither endpoint exists when the management port is the API port`() {
        JdbcUtils.jdbcClient.sql(
            "INSERT INTO TICKET (ticket, ttl, user_name, client_application_id, purpose) " +
                "VALUES ('AN_EXPIRED_TICKET', 1, 'a user', '', 'RESET_PASSWORD')"
        ).update()

        assertThat(apiPort).isEqualTo(port)
        // the actuator itself is there, so a 404 is the endpoint's absence
        assertThat(status("GET", "/actuator/health")).isNotEqualTo(404)
        assertThat(status("POST", "/actuator/tenant-setup")).isEqualTo(404)
        assertThat(status("POST", "/actuator/database-clean-up")).isEqualTo(404)

        assertThat(count("ROLE")).isZero()
        assertThat(count("ACCOUNT")).isZero()
        assertThat(count("TICKET")).isEqualTo(1)
    }
}
