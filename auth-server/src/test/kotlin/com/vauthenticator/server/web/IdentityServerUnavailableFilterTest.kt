package com.vauthenticator.server.web

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class IdentityServerUnavailableFilterTest {

    private val uut = IdentityServerUnavailableFilter { it.requestURI.startsWith("/api") }
    private val outage = ServletException("Request processing failed", IdentityServerUnavailableException("no answer"))
    private val response = MockHttpServletResponse()

    @Test
    fun `an app gets JSON, and keeps the headers already set but not what was written`() {
        uut.doFilter(MockHttpServletRequest("GET", "/api/something"), response) { _, answer ->
            answer as MockHttpServletResponse
            answer.addHeader("Access-Control-Allow-Origin", "http://an-app")
            answer.writer.write("half an answer")
            throw outage
        }

        assertThat(response.status).isEqualTo(503)
        assertThat(response.contentAsString).startsWith("""{"error":"temporarily_unavailable"""")
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("http://an-app")
        assertThat(response.getHeader("Retry-After")).isNull()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the log blames no server`(output: CapturedOutput) {
        uut.doFilter(MockHttpServletRequest("GET", "/api/something"), response) { _, _ -> throw outage }

        assertThat(output.all).contains("No answer about an account: no answer")
    }

    @Test
    fun `a page gets the error page`() {
        uut.doFilter(MockHttpServletRequest("GET", "/a-page"), response) { _, _ -> throw outage }

        assertThat(response.status).isEqualTo(503)
        assertThat(response.isCommitted).isTrue()
    }

    @Test
    fun `any other failure goes on, and so does an outage after the answer has left`() {
        val failure = IllegalStateException("something else")
        assertThatThrownBy { uut.doFilter(MockHttpServletRequest("GET", "/api/a"), response, FilterChain { _, _ -> throw failure }) }
            .isSameAs(failure)

        assertThatThrownBy {
            uut.doFilter(MockHttpServletRequest("GET", "/api/b"), response) { _, answer ->
                answer.flushBuffer()
                throw outage
            }
        }.isSameAs(outage)
    }
}
