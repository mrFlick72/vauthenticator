package com.vauthenticator.server.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountMandatoryAction.NO_ACTION
import com.vauthenticator.server.account.domain.RefusalReason
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * An identity server for the tests of the whole server: the operations of its internal API (`internal-api/` in the
 * tests of `identity-server`) over HTTP, on accounts in memory. What it only needs to remember, it counts: whether a
 * wrong password locks an account is tested in `identity-server`.
 */
class StubIdentityServer : AutoCloseable {

    class Asked(val operation: String, val request: JsonNode)

    private class Silence(val operation: String?) {
        val end = CountDownLatch(1)
    }

    private class Stored(val account: AccountHolder, val password: String, val refusal: RefusalReason?)

    private val json = JsonMapper.builder().build()
    private val accounts = ConcurrentHashMap<String, Stored>()
    private val resetTickets = ConcurrentHashMap<String, String>()
    private val verificationTickets = ConcurrentHashMap<String, String>()
    private val address: InetSocketAddress
    private lateinit var server: HttpServer
    private lateinit var executor: ExecutorService

    @Volatile
    private var silence: Silence? = null

    @Volatile
    private var onlyAnswer: Int? = null

    val asked = CopyOnWriteArrayList<Asked>()
    val baseUrl: String

    init {
        address = start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        baseUrl = "http://127.0.0.1:${address.port}"
    }

    /** @param refusal why a login with the right password is refused */
    fun has(account: AccountHolder, password: String, refusal: RefusalReason? = null) {
        accounts[account.username] = Stored(account, password, refusal)
    }

    fun forgets(username: String) {
        accounts.remove(username)
    }

    fun accountFor(username: String): AccountHolder? = accounts[username]?.account

    fun passwordOf(username: String): String? = accounts[username]?.password

    fun resetTicketFor(username: String) = "a-reset-ticket".also { resetTickets[it] = username }

    fun verificationTicketFor(username: String) = "a-verification-ticket".also { verificationTickets[it] = username }

    fun asked(operation: String): List<JsonNode> = asked.filter { it.operation == operation }.map { it.request }

    /** Connections are closed and refused, until it is started again at the same address. */
    fun stop() {
        server.stop(0)
        executor.shutdownNow()
    }

    fun startAgain() {
        start(address)
    }

    /** What [use] does, it does without an identity server. */
    fun <T> whileStopped(use: () -> T): T {
        stop()
        return try {
            use()
        } finally {
            startAgain()
        }
    }

    /** While [use] runs, requests are taken and never answered: those of [operation], or all of them. */
    fun <T> whileSilent(operation: String? = null, use: () -> T): T {
        val silence = Silence(operation)
        this.silence = silence
        return try {
            use()
        } finally {
            this.silence = null
            silence.end.countDown()
        }
    }

    /** While [use] runs, every request is answered with [status] and nothing else. */
    fun <T> whileAnswering(status: Int, use: () -> T): T {
        onlyAnswer = status
        return try {
            use()
        } finally {
            onlyAnswer = null
        }
    }

    override fun close() = stop()

    private fun start(address: InetSocketAddress): InetSocketAddress {
        executor = Executors.newCachedThreadPool()
        server = HttpServer.create(address, 0).apply {
            executor = this@StubIdentityServer.executor
            createContext("/internal/") { it.use(::answer) }
            start()
        }
        return server.address
    }

    private fun answer(exchange: HttpExchange) {
        val operation = exchange.requestURI.toString().removePrefix("/internal/")
        val request = json.readTree(exchange.requestBody.readAllBytes())
        asked += Asked(operation, request)
        silence?.takeIf { it.operation == null || it.operation == operation }?.end?.await()
        onlyAnswer?.let { return exchange.sendResponseHeaders(it, -1) }
        if (exchange.requestHeaders.getFirst("Authorization")?.startsWith("Bearer ey") != true) {
            return exchange.sendResponseHeaders(401, -1)
        }
        when (operation) {
            "account-lookup" -> exchange.answer(200, mapOf("account" to accountFor(request.text("username"))))
            "password-check" -> exchange.answer(200, passwordCheck(request))
            "signup" -> exchange.refuseOr(201, signup(request))
            "reset-password-challenge" -> exchange.refuseOr(204, null)
            "password-reset" -> exchange.refuseOr(204, resetPassword(request))
            "email-verification" -> exchange.refuseOr(204, verifyEmail(request))
            "mandatory-password-change" -> exchange.refuseOr(204, changePassword(request))
            else -> exchange.sendResponseHeaders(404, -1)
        }
    }

    private fun passwordCheck(request: JsonNode): Map<String, Any> {
        val stored = accounts[request.text("username")]
        val refusal = when {
            stored == null -> RefusalReason.BAD_CREDENTIALS
            stored.refusal != null -> stored.refusal
            stored.password != request.text("password") -> RefusalReason.BAD_CREDENTIALS
            else -> null
        }
        return if (refusal == null) mapOf("outcome" to "PROVEN", "account" to stored!!.account)
        else mapOf("outcome" to "REFUSED", "reason" to refusal.name)
    }

    private fun signup(request: JsonNode): String? {
        val email = request.text("email")
        if (accounts.containsKey(email)) return "ACCOUNT_EXISTS"
        if (refused(request.text("password"))) return "PASSWORD_POLICY"
        has(
            AccountHolder(
                username = email, email = email, emailVerified = false,
                firstName = request.text("firstName"), lastName = request.text("lastName"),
                birthDate = null, phone = null, locale = null, authorities = setOf("ROLE_USER"), groups = emptySet(),
                enabled = false, accountNonLocked = false, mandatoryAction = NO_ACTION
            ),
            request.text("password")
        )
        return null
    }

    private fun resetPassword(request: JsonNode): String? {
        val username = resetTickets[request.text("ticket")] ?: return "INVALID_TICKET"
        return change(username, request.text("newPassword")).also { if (it == null) resetTickets.clear() }
    }

    private fun verifyEmail(request: JsonNode): String? {
        val username = verificationTickets.remove(request.text("ticket")) ?: return "INVALID_TICKET"
        val stored = accounts.getValue(username)
        has(stored.account.copy(emailVerified = true, enabled = true, accountNonLocked = true), stored.password)
        return null
    }

    private fun changePassword(request: JsonNode) = change(request.text("username"), request.text("newPassword"))

    private fun change(username: String, newPassword: String): String? {
        val account = accountFor(username) ?: return "ACCOUNT_NOT_FOUND"
        if (refused(newPassword)) return "PASSWORD_POLICY"
        has(account.copy(mandatoryAction = NO_ACTION), newPassword)
        return null
    }

    // the policy of the tests: a special symbol
    private fun refused(password: String) = password.all { it.isLetterOrDigit() }

    private fun JsonNode.text(field: String) = get(field).stringValue()

    private fun HttpExchange.refuseOr(done: Int, refusal: String?) =
        if (refusal == null) sendResponseHeaders(done, -1)
        else answer(422, mapOf("reason" to refusal, "message" to "refused"))

    private fun HttpExchange.answer(status: Int, body: Any) {
        val bytes = json.writeValueAsBytes(body)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }
}
