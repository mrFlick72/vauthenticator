package com.vauthenticator.identity

import com.vauthenticator.identity.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The whole server, started while nothing answers where the authorization server and the broker should be. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "identity.cors.allowed-origins=http://management.example.com",
        "spring.kafka.bootstrap-servers=127.0.0.1:1"
    ]
)
class IdentityServerStartTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun database(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
        }
    }

    @LocalServerPort
    var apiPort: Int = 0

    @LocalManagementPort
    var managementPort: Int = 0

    private val http = HttpClient.newHttpClient()

    private fun get(port: Int, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).GET().build(),
        HttpResponse.BodyHandlers.ofString()
    )

    private fun preflight(origin: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort/api/roles"))
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "DELETE")
            .header("Access-Control-Request-Headers", "authorization,content-type")
            .build(),
        HttpResponse.BodyHandlers.ofString()
    )

    @Test
    fun `starts when the authorization server and the broker cannot be reached`() {
        val health = get(managementPort, "/actuator/health")

        assertThat(health.statusCode()).isEqualTo(200)
        assertThat(health.body()).contains("\"status\":\"UP\"")
    }

    // Spring Boot's tests move a management port of its own to a random one, and leave a shared one shared
    @Test
    fun `the actuator is not served on the API port`() {
        assertThat(managementPort).isNotEqualTo(apiPort)
        assertThat(get(apiPort, "/actuator/health").statusCode()).isEqualTo(404)
    }

    // the actuator has no authentication: the operator exposes these two, none is by default
    @Test
    fun `the Tenant Setup and the clean-up are not exposed unless configured`() {
        listOf("tenant-setup", "database-clean-up").forEach {
            val response = http.send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:$managementPort/actuator/$it"))
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )

            assertThat(response.statusCode()).isEqualTo(404)
        }
    }

    @Test
    fun `the API refuses a caller without a bearer token`() {
        assertThat(get(apiPort, "/api/roles").statusCode()).isEqualTo(401)
    }

    @Test
    fun `a configured origin may call the API from the browser`() {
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
    fun `does not start without the address of the pages the links open`() {
        val failure = assertThrows(Exception::class.java) {
            SpringApplication(IdentityServerApplication::class.java).run(
                "--server.port=0",
                "--management.server.port=-1",
                "--identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
                "--spring.datasource.url=${JdbcUtils.URL}",
                "--spring.datasource.username=${JdbcUtils.USER}",
                "--spring.datasource.password=${JdbcUtils.PASSWORD}"
            ).close()
        }

        assertThat(failure).hasStackTraceContaining("identity.front-channel-base-url")
    }
}
