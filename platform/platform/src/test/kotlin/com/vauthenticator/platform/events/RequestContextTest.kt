package com.vauthenticator.platform.events

import com.vauthenticator.platform.extensions.toSha256
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpSession
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.time.Instant

class RequestContextTest {

    @BeforeEach
    @AfterEach
    fun resetRequestAttributes() {
        RequestContextHolder.resetRequestAttributes()
    }

    @Test
    fun `the context of the current request references the session by its SHA-256, never by its id`() {
        val request = MockHttpServletRequest().apply {
            remoteAddr = "10.0.0.1"
            addHeader("User-Agent", "a browser")
            setSession(MockHttpSession(null, "A_SESSION_ID"))
        }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))

        assertEquals(RequestContext("10.0.0.1", "a browser", "A_SESSION_ID".toSha256()), RequestContext.current())
    }

    @Test
    fun `without a request there is no context`() {
        assertNull(RequestContext.current())
    }

    @Test
    fun `an event says who the caller acts for`() {
        aRequestFrom("10.0.0.1")
        val actedFor = RequestContext("192.168.1.1", "the account holder's browser", "A_SESSION_REFERENCE")

        RequestContext.actFor(actedFor)

        assertEquals(actedFor, anEvent().requestContext)
    }

    @Test
    fun `the context acted for ends with its request`() {
        aRequestFrom("10.0.0.1")
        RequestContext.actFor(RequestContext("192.168.1.1", null, null))

        aRequestFrom("10.0.0.2")

        assertEquals("10.0.0.2", RequestContext.current()?.ipAddress)
    }

    @Test
    fun `without a request there is nobody to act for`() {
        RequestContext.actFor(RequestContext("192.168.1.1", null, null))

        assertNull(RequestContext.current())
    }

    // an event can be created by work that outlives the request it was started by
    @Test
    fun `a completed request still has its context`() {
        val attributes = ServletRequestAttributes(MockHttpServletRequest().apply { remoteAddr = "10.0.0.1" })
        RequestContextHolder.setRequestAttributes(attributes)

        attributes.requestCompleted()

        assertEquals("10.0.0.1", RequestContext.current()?.ipAddress)
    }

    private fun aRequestFrom(address: String) {
        val request = MockHttpServletRequest().apply { remoteAddr = address }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
    }

    private fun anEvent() =
        object : VAuthenticatorEvent("A_PRINCIPAL", "A_CLIENT_ID", Instant.EPOCH, "A_PAYLOAD") {}
}
