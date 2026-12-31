package com.vauthenticator.identity.config

import com.fasterxml.jackson.annotation.JsonInclude
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.platform.events.RequestContext
import org.springframework.web.bind.annotation.RestController

/**
 * An endpoint of the internal API, under `/internal`: the refusals of [InternalApiExceptionAdvice] are its own, and
 * `InternalApiSecurityConfig` asks its callers for the internal token.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@RestController
annotation class InternalEndPoint

/** The request the authorization server was answering when it called: the events are about it. */
data class InternalRequestContext(
    val ipAddress: String,
    val userAgent: String? = null,
    val sessionReference: String? = null
) {
    fun actFor() = RequestContext.actFor(RequestContext(ipAddress, userAgent, sessionReference))
}

/** An account as the internal API answers it: never its password, and nothing the contract does not name. */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class InternalAccount(
    val username: String,
    val email: String,
    val emailVerified: Boolean,
    val firstName: String,
    val lastName: String,
    val birthDate: String?,
    val phone: String?,
    val locale: String?,
    val authorities: List<String>,
    val groups: List<String>,
    val enabled: Boolean,
    val accountNonLocked: Boolean,
    val mandatoryAction: String
) {
    // Spring writes what it answers to the debug log
    override fun toString(): String = "InternalAccount(*****)"
}

fun Account.internalRepresentation() = InternalAccount(
    username = username,
    email = email,
    emailVerified = emailVerified,
    firstName = firstName,
    lastName = lastName,
    birthDate = birthDate?.iso8601FormattedDate(),
    phone = phone?.formattedPhone()?.ifBlank { null },
    locale = locale?.formattedLocale(),
    authorities = authorities.sorted(),
    groups = groups.sorted(),
    enabled = enabled,
    accountNonLocked = accountNonLocked,
    mandatoryAction = mandatoryAction.name
)
