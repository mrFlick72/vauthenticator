package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.platform.events.RequestContext
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.Semaphore

/** The operation every refresh, `/userinfo`, authorization request and MFA call needs. */
const val ACCOUNT_LOOKUP = "account-lookup"

/**
 * Calls the internal API of the identity server (root ADR 0006), once: a request is never sent again, because a
 * repeated password check counts twice. Whatever the contract does not name as an answer is an
 * [IdentityServerUnavailableException].
 *
 * What is asked and answered is never in the URL, nor in the message or cause of an exception: HTTP and JSON
 * libraries quote the text they fail on, so their exceptions are only named.
 *
 * @param maxConcurrentCalls how many calls may wait for an answer at once. One more fails without being sent, so that an
 * identity server that is slow to answer does not hold every thread of this server.
 * @param maxConcurrentSlowCalls how many of them may be other than an [ACCOUNT_LOOKUP]: most of those hash a password or
 * publish an event, and many logins at once must leave room for the lookups.
 */
class IdentityServerClient(
    private val restClient: RestClient,
    private val internalTokenFactory: InternalTokenFactory,
    private val objectMapper: ObjectMapper,
    maxConcurrentCalls: Int,
    maxConcurrentSlowCalls: Int
) {

    init {
        check(maxConcurrentCalls > 0) { "identity-server.max-concurrent-calls must be more than zero" }
        check(maxConcurrentSlowCalls in 1..<maxConcurrentCalls) {
            "identity-server.max-concurrent-slow-calls must be more than zero and less than " +
                    "identity-server.max-concurrent-calls: they are $maxConcurrentSlowCalls and $maxConcurrentCalls"
        }
    }

    private val calls = Semaphore(maxConcurrentCalls)
    private val slowCalls = Semaphore(maxConcurrentSlowCalls)

    /** @return what [read] makes of the answer */
    fun <T> ask(operation: String, request: Map<String, Any?>, read: (JsonNode) -> T): T {
        val answer = post(operation, request)
        if (answer.status != HttpStatus.OK.value()) throw unexpected(operation, answer)
        return try {
            read(objectMapper.readTree(answer.body))
        } catch (e: JacksonException) {
            throw IdentityServerUnavailableException("$operation: the answer is not JSON (${e.javaClass.simpleName})")
        } catch (e: UnreadableAnswerException) {
            throw IdentityServerUnavailableException("$operation: ${e.message}")
        }
    }

    /** @param refusals the exception of each refusal [operation] can have, by its reason */
    fun tell(
        operation: String,
        request: Map<String, Any?>,
        done: HttpStatus,
        refusals: Map<String, (String) -> RuntimeException>
    ) {
        val answer = post(operation, request)
        if (answer.status != done.value()) throw refusal(answer, refusals) ?: unexpected(operation, answer)
    }

    private fun refusal(answer: Answer, refusals: Map<String, (String) -> RuntimeException>): RuntimeException? {
        if (answer.status != HttpStatus.UNPROCESSABLE_CONTENT.value()) return null
        val body = try {
            objectMapper.readTree(answer.body)
        } catch (_: JacksonException) {
            return null
        }
        val reason = body.path("reason").stringValue(null) ?: return null
        return refusals[reason]?.invoke(body.path("message").stringValue(reason))
    }

    private fun unexpected(operation: String, answer: Answer) =
        IdentityServerUnavailableException("$operation: answered ${answer.status}")

    private fun post(operation: String, request: Map<String, Any?>): Answer =
        if (operation == ACCOUNT_LOOKUP) calls.permit(operation) { send(operation, request) }
        else slowCalls.permit(operation) { calls.permit(operation) { send(operation, request) } }

    private fun Semaphore.permit(operation: String, call: () -> Answer): Answer {
        if (!tryAcquire()) {
            throw IdentityServerUnavailableException("$operation: not sent, too many calls are waiting for an answer")
        }
        return try {
            call()
        } finally {
            release()
        }
    }

    private fun send(operation: String, request: Map<String, Any?>): Answer {
        val token = internalToken(operation)
        // bytes: the debug log of the client writes any other body as text
        val body = objectMapper.writeValueAsString(request.filterValues { it != null }).toByteArray()
        return try {
            restClient.post().uri("/internal/$operation")
                .headers { it.setBearerAuth(token) }
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange { _, response -> Answer(response.statusCode.value(), response.body.readAllBytes()) }
        } catch (e: Exception) {
            throw IdentityServerUnavailableException("$operation: no answer (${(e.cause ?: e).javaClass.simpleName})")
        }
    }

    private fun internalToken(operation: String): String = try {
        internalTokenFactory.token()
    } catch (e: RuntimeException) {
        throw IdentityServerUnavailableException("$operation: no internal token", e)
    }

    private class Answer(val status: Int, val body: ByteArray)
}

/** @param what the field, never its value */
class UnreadableAnswerException(what: String) : RuntimeException("the answer has no readable $what")

/** The request this server is answering: the events of the identity server are about it. */
fun currentContext(): Map<String, String?> = RequestContext.current().let {
    mapOf(
        "ipAddress" to it?.ipAddress.orEmpty(),
        "userAgent" to it?.userAgent,
        "sessionReference" to it?.sessionReference
    ).filterValues { value -> value != null }
}
