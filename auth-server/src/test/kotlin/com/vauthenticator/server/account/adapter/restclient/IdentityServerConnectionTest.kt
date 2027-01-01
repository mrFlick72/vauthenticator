package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.PasswordCheck
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.logging.LogLevel
import org.springframework.boot.logging.LoggingSystem
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private const val PASSWORD = "A_Passw0rd!"

/** The connection to the identity server, over a real socket: a password check that is sent twice counts twice. */
class IdentityServerConnectionTest {

    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val connections = CopyOnWriteArrayList<Socket>()
    private val requests = AtomicInteger()
    private val tokens = mockk<InternalTokenFactory> { every { token() } returns "an-internal-token" }

    @AfterEach
    fun tearDown() {
        connections.forEach { it.close() }
        socket.close()
    }

    @Test
    fun `a request whose connection is closed without an answer is not sent again`() {
        serve { it.close() }

        assertOutage()
        assertThat(requests.get()).isEqualTo(1)
    }

    @Test
    fun `a kept connection closed under the next request is not a second request`() {
        serve { connection ->
            if (requests.get() == 1) connection.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}")
            else connection.close()
        }
        val checker = checker()

        checker.check("jane", PASSWORD, null)
        assertThatThrownBy { checker.check("jane", PASSWORD, null) }
            .isInstanceOf(IdentityServerUnavailableException::class.java)

        assertThat(requests.get()).isEqualTo(2)
    }

    @Test
    fun `a connection is used again`() {
        serve { it.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}") }
        val checker = checker()

        repeat(3) { checker.check("jane", PASSWORD, null) }

        assertThat(requests.get()).isEqualTo(3)
        assertThat(connections).hasSize(1)
    }

    @ParameterizedTest
    @ValueSource(strings = ["302 Found", "307 Temporary Redirect", "308 Permanent Redirect", "503 Service Unavailable"])
    fun `a redirect is not followed, and a busy server is not asked again`(status: String) {
        serve { it.answer(status, "Location: http://127.0.0.1:${socket.localPort}/elsewhere\r\nRetry-After: 0\r\n", "") }

        assertOutage()
        assertThat(requests.get()).isEqualTo(1)
    }

    @Test
    fun `no answer in time is an outage, also half way through it`() {
        serve { }
        assertOutage()

        serve { connection ->
            connection.getOutputStream().apply {
                write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 1000\r\n\r\n{".toByteArray())
                flush()
            }
        }
        assertOutage()
    }

    @Test
    fun `a refused connection is an outage`() {
        socket.close()

        assertOutage()
    }

    @Test
    fun `a slow call over its limit is an outage at once, and neither sent nor given a token`() {
        val checker = checker(maxConcurrentSlowCalls = 1)
        // the second call is made while the first one waits for its answer
        lateinit var second: Throwable
        serve { connection ->
            second = catchThrowable { checker.check("jane", PASSWORD, null) }
            connection.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}")
        }

        assertThat(checker.check("jane", PASSWORD, null)).isInstanceOf(PasswordCheck.Refused::class.java)

        assertThat(second).isInstanceOf(IdentityServerUnavailableException::class.java).hasMessageContaining("not sent")
        assertThat(requests.get()).isEqualTo(1)
        verify(exactly = 1) { tokens.token() }
    }

    @Test
    fun `an account lookup goes on while the slow calls are at their limit`() {
        val client = client(maxConcurrentCalls = 2, maxConcurrentSlowCalls = 1)
        lateinit var lookup: Any
        serve { connection ->
            if (requests.get() == 1) {
                lookup = runCatching { RestClientAccountHolders(client).find("jane") }
                connection.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}")
            } else connection.answer("200 OK", "", "{\"account\":null}")
        }

        assertThat(RestClientPasswordChecker(client).check("jane", PASSWORD, null)).isInstanceOf(PasswordCheck.Refused::class.java)

        assertThat(lookup).isEqualTo(Result.success(null))
    }

    @Test
    fun `a slow call over the limit of all calls is not sent, and gives its own place back`() {
        val client = client(maxConcurrentCalls = 2, maxConcurrentSlowCalls = 1)
        val holders = RestClientAccountHolders(client)
        val checker = RestClientPasswordChecker(client)
        lateinit var refused: Throwable
        // the second lookup is made while the first one waits, and the password check while both do
        serve { connection ->
            if (requests.get() == 1) holders.find("john")
            else refused = catchThrowable { checker.check("jane", PASSWORD, null) }
            connection.answer("200 OK", "", "{\"account\":null}")
        }

        assertThat(holders.find("jane")).isNull()

        assertThat(refused).isInstanceOf(IdentityServerUnavailableException::class.java).hasMessageContaining("not sent")
        assertThat(requests.get()).isEqualTo(2)
        serve { it.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}") }
        assertThat(checker.check("jane", PASSWORD, null)).isInstanceOf(PasswordCheck.Refused::class.java)
    }

    @Test
    fun `a call gives its places back however it ends`() {
        // a place of either limit that is not given back refuses a later call
        val checker = checker(maxConcurrentCalls = 2, maxConcurrentSlowCalls = 1)
        fun assertFails(message: String) =
            assertThatThrownBy { checker.check("jane", PASSWORD, null) }.hasMessageContaining(message)

        every { tokens.token() } throws IllegalStateException() andThen "an-internal-token"
        assertFails("no internal token")
        serve { }
        assertFails("no answer")
        serve { it.close() }
        assertFails("no answer")
        serve { it.answer("500 Internal Server Error", "", "") }
        assertFails("answered 500")
        serve { it.answer("200 OK", "", "not json") }
        assertFails("not JSON")

        serve { it.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}") }
        assertThat(checker.check("jane", PASSWORD, null)).isInstanceOf(PasswordCheck.Refused::class.java)
    }

    @Test
    fun `any failure of the client is an outage, named by its class only`() {
        val failing = RestClient.builder().requestFactory { _, _ -> throw IllegalStateException("for jane@example.com") }
        val checker =
            RestClientPasswordChecker(IdentityServerClient(failing.build(), tokens, JsonMapper.builder().build(), 2, 1))

        assertThatThrownBy { checker.check("jane@example.com", PASSWORD, null) }
            .isInstanceOf(IdentityServerUnavailableException::class.java)
            .hasMessage("password-check: no answer (IllegalStateException)")
            .hasNoCause()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the debug log of the client shows neither who logs in nor the password nor the token`(output: CapturedOutput) {
        val logging = LoggingSystem.get(javaClass.classLoader)
        val loggers = listOf("org.springframework.web", "org.springframework.http")
        loggers.forEach { logging.setLogLevel(it, LogLevel.TRACE) }
        try {
            serve { it.answer("200 OK", "", "{\"outcome\":\"REFUSED\",\"reason\":\"LOCKED\"}") }
            checker().check("jane@example.com", PASSWORD, null)
        } finally {
            loggers.forEach { logging.setLogLevel(it, null) }
        }

        assertThat(output.all).contains("DefaultRestClient")
            .doesNotContain("jane@example.com", PASSWORD, "an-internal-token")
    }

    private fun checker(maxConcurrentCalls: Int = 10, maxConcurrentSlowCalls: Int = 5) =
        RestClientPasswordChecker(client(maxConcurrentCalls, maxConcurrentSlowCalls))

    private fun client(maxConcurrentCalls: Int, maxConcurrentSlowCalls: Int): IdentityServerClient {
        val client = identityServerRestClient(
            RestClient.builder(), "http://127.0.0.1:${socket.localPort}", Duration.ofMillis(500), Duration.ofMillis(300)
        )
        return IdentityServerClient(
            client, tokens, JsonMapper.builder().build(), maxConcurrentCalls, maxConcurrentSlowCalls
        )
    }

    private fun assertOutage() {
        assertThatThrownBy { checker().check("jane@example.com", PASSWORD, null) }
            .isInstanceOf(IdentityServerUnavailableException::class.java)
            .satisfies({ assertThat(it.stackTraceToString()).doesNotContain("jane@example.com", PASSWORD) })
    }

    @Volatile
    private var answer: ((Socket) -> Unit)? = null

    private fun serve(answer: (Socket) -> Unit) {
        val started = this.answer != null
        this.answer = answer
        if (started) return
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val connection = runCatching { socket.accept() }.getOrNull() ?: break
                connections += connection
                thread(isDaemon = true) { runCatching { while (connection.readRequest()) this.answer!!(connection) } }
            }
        }
    }

    private fun Socket.readRequest(): Boolean {
        val input = getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0) return false
            head.append(next.toChar())
        }
        val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        input.readNBytes(length)
        requests.incrementAndGet()
        return true
    }

    private fun Socket.answer(status: String, headers: String, body: String) {
        getOutputStream().apply {
            write("HTTP/1.1 $status\r\n${headers}Content-Length: ${body.length}\r\n\r\n$body".toByteArray())
            flush()
        }
    }
}
