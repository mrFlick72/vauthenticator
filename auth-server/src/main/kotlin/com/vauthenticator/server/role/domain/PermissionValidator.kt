package com.vauthenticator.server.role.domain

import com.vauthenticator.server.extentions.clientAppId
import com.vauthenticator.server.extentions.hasEnoughScopes
import com.vauthenticator.server.extentions.oauth2ClientId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.InsufficientClientApplicationScopeException
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.oauth2.clientapp.ext.hasEnoughScopes
import jakarta.servlet.http.HttpSession
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

//todo to add scope validation for the admin:full-access scope
class PermissionValidator(private val clientApplicationRepository: ClientApplicationRepository) {

    companion object {
        val logger: Logger = LoggerFactory.getLogger(PermissionValidator::class.java.name)
    }

    fun validate(
        authentication: Authentication?,
        session: HttpSession,
        scopes: Scopes
    ) {
        (authentication as? JwtAuthenticationToken)?.let {
            principalScopesValidation(it, scopes)
        } ?: validate(session, scopes)
    }

    fun validate(
        authentication: Authentication?,
        scopes: Scopes
    ): JwtAuthenticationToken {
        val principal = jwtAuthenticationOf(authentication)
        principalScopesValidation(principal, scopes)
        return principal
    }

    fun jwtAuthenticationOf(authentication: Authentication?): JwtAuthenticationToken =
        authentication as? JwtAuthenticationToken
            ?: throw JwtAuthenticationRequiredException("a bearer JWT is required for this use case")

    /** The client app of the browser's session, which has to have the scopes. */
    fun validate(
        session: HttpSession,
        scopes: Scopes
    ): ClientAppId {
        val clientAppId = session.oauth2ClientId()
            ?: throw ClientApplicationNotResolvedException("no client app found in session")

        val clientApplication = clientApplicationRepository.findOne(clientAppId)
            ?: throw ClientApplicationNotResolvedException("the client app ${clientAppId.content} in session was not found")

        logger.debug("clientApplication.hasEnoughScopes(scopes) ${clientApplication.hasEnoughScopes(scopes)}")
        logger.debug("scopes {}", scopes)
        logger.debug("clientApplication.scopes {}", clientApplication.scopes)
        if (!clientApplication.hasEnoughScopes(scopes)) {
            throw InsufficientClientApplicationScopeException("The client app ${clientApplication.clientAppId.content} does not support this use case........ consider to add ${scopes.content.map { it.content }} as scope")
        }
        return clientAppId
    }

    private fun principalScopesValidation(
        principal: JwtAuthenticationToken,
        scopes: Scopes
    ) {
        logger.debug("principal.hasEnoughScopes(scopes) ${principal.hasEnoughScopes(scopes)}")
        logger.debug("scopes {}", scopes)
        logger.debug("principal.scopes ${principal.token.getClaimAsString("scope")}")

        if (!principal.hasEnoughScopes(scopes)) {
            throw InsufficientClientApplicationScopeException("The client app ${principal.clientAppId().content} used by a principal does not support this use case........ consider to add ${scopes.content.map { it.content }} as scope")
        }
    }
}
