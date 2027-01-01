package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.platform.events.RequestContext
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.ResponseCreator
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.web.client.RestClient
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

private const val INTERNAL_TOKEN = "an-internal-token"

/** The identity server as its own contract tests describe it: the examples are its files. */
class IdentityServerMock {

    private val builder = RestClient.builder().baseUrl("http://identity-server")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val internalTokenFactory = mockk<InternalTokenFactory> { every { token() } returns INTERNAL_TOKEN }

    val client = IdentityServerClient(
        builder.build(), internalTokenFactory, JsonMapper.builder().build(),
        maxConcurrentCalls = 10, maxConcurrentSlowCalls = 5
    )

    fun expect(operation: String, requestExample: String, answer: ResponseCreator) {
        server.expect(requestTo("http://identity-server/internal/$operation"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer $INTERNAL_TOKEN"))
            .andExpect(header("Content-Type", MediaType.APPLICATION_JSON_VALUE))
            .andExpect(content().json(example(requestExample)))
            .andRespond(answer)
    }

    fun answers(operation: String, answer: ResponseCreator) {
        server.expect(requestTo("http://identity-server/internal/$operation")).andRespond(answer)
    }

    fun noTokenFor(cause: RuntimeException) {
        every { internalTokenFactory.token() } throws cause
    }

    // fails on a second request too: only the expected ones are answered
    fun verify() = server.verify()

    companion object {
        fun example(name: String): String =
            Files.readString(Path.of("../identity-server/src/test/resources/internal-api/$name.json"))

        fun answer(status: Int, body: String) =
            withStatus(HttpStatus.valueOf(status)).contentType(MediaType.APPLICATION_JSON).body(body)

        fun anExample(name: String, status: Int = 200) = answer(status, example(name))

        /** The request of the examples. */
        fun browserRequest() {
            RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest()))
            RequestContext.actFor(
                RequestContext(
                    ipAddress = "203.0.113.7",
                    userAgent = "Mozilla/5.0",
                    sessionReference = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
                )
            )
        }
    }
}
