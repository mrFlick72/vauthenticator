package com.vauthenticator.server.web

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

private const val TEMPORARILY_UNAVAILABLE =
    """{"error":"temporarily_unavailable","error_description":"The service is not available right now, try again later"}"""

/**
 * Answers `503` when the identity server did not answer, wherever it was asked: the security filters, a controller or
 * the token endpoint. It stays outside Spring Security's filters. The login form is not answered here: it goes back to
 * its page (`SessionSafeFailureHandler`).
 *
 * @param calledByAnApp the requests answered with JSON; the others show the error page
 */
class IdentityServerUnavailableFilter(private val calledByAnApp: RequestMatcher) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) =
        try {
            filterChain.doFilter(request, response)
        } catch (e: Exception) {
            // Spring MVC wraps what a controller throws
            val outage = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<IdentityServerUnavailableException>().firstOrNull()
            if (outage == null || response.isCommitted) throw e
            // the path is left out: it may hold a ticket
            logger.error("The identity server did not answer: ${outage.message}", outage)
            answer(request, response)
        }

    private fun answer(request: HttpServletRequest, response: HttpServletResponse) {
        if (!calledByAnApp.matches(request)) {
            return response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value())
        }
        // not reset(): a browser app reads the answer only with the CORS headers already set
        response.resetBuffer()
        response.status = HttpStatus.SERVICE_UNAVAILABLE.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        try {
            response.outputStream.write(TEMPORARILY_UNAVAILABLE.toByteArray())
        } catch (_: IllegalStateException) {
            // the answer was begun with the writer, and a response has only one of the two
            response.writer.write(TEMPORARILY_UNAVAILABLE)
        }
    }
}
