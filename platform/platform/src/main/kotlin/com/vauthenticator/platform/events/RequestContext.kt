package com.vauthenticator.platform.events

import com.vauthenticator.platform.extensions.toSha256
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

private const val ACTING_FOR = "com.vauthenticator.platform.events.RequestContext.actingFor"

/**
 * Where an event came from: the request it was created in. The session is referenced by the SHA-256 of its id,
 * never by the id itself, because a session id is a credential and events end up in logs (ADR 0016).
 */
data class RequestContext(
    val ipAddress: String,
    val userAgent: String?,
    val sessionReference: String?
) {
    companion object {
        /**
         * The context of the request bound to the current thread, or null when there is none (e.g. a scheduled job).
         * It is the one given to [actFor], when this request has one.
         */
        fun current(): RequestContext? {
            val request = currentRequest() ?: return null
            return request.getAttribute(ACTING_FOR) as? RequestContext
                ?: RequestContext(
                    ipAddress = request.remoteAddr,
                    userAgent = request.getHeader("User-Agent"),
                    sessionReference = request.getSession(false)?.id?.toSha256()
                )
        }

        /**
         * For a server that is called by another one on somebody's behalf: the events of the current request are about
         * [context], not about the calling server. It ends with the request. Without a request it does nothing.
         */
        fun actFor(context: RequestContext) {
            currentRequest()?.setAttribute(ACTING_FOR, context)
        }

        private fun currentRequest() =
            (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request
    }
}
