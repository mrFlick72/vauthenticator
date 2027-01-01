package com.vauthenticator.server.oauth2.clientapp.domain

import com.vauthenticator.server.role.domain.Administration
import com.vauthenticator.server.web.ValidationResult

private val SCOPE_SEPARATORS = "[,\\s]+".toRegex()

/**
 * Only an Administrator writes a client app that has, or would get, the Full-Access Scope (ADR 0017). Any write
 * counts, not only a scope change: a new secret, grant type or redirect URI takes an Administrator client app over
 * as surely as granting the scope.
 * Nobody, an Administrator included, saves a client app with the internal scope: it is reserved to this server's own
 * token (root ADR 0006).
 * Every writer of client apps calls it before writing; `AdministrationArchitectureTest` fails the build otherwise.
 */
class ClientApplicationAdministration(private val administration: Administration) {

    fun checkSave(stored: ClientApplication?, requested: ClientApplication) {
        refuseTheInternalScope(requested)
        if (isAdministrator(stored) || isAdministrator(requested)) {
            administration.requireAdministrator()
        }
    }

    fun checkDelete(stored: ClientApplication?) {
        if (isAdministrator(stored)) {
            administration.requireAdministrator()
        }
    }

    private fun refuseTheInternalScope(requested: ClientApplication) {
        // a client app's scopes are stored as one text, separated by commas, and a token separates them by spaces
        val scopes = requested.scopes.content.flatMap { it.content.split(SCOPE_SEPARATORS) }.map { it.trim() }
        if (Scope.INTERNAL_IDENTITY.content in scopes) {
            throw InvalidAppDataException.exceptionFrom(
                mutableMapOf(
                    "client_application.scopes" to ValidationResult(
                        errorsCode = listOf("client_application.scopes.reserved"),
                        errorMessage = "The scope ${Scope.INTERNAL_IDENTITY.content} is reserved to the authorization server"
                    )
                )
            )
        }
    }

    private fun isAdministrator(clientApp: ClientApplication?) =
        clientApp?.scopes?.content.orEmpty().contains(Scope.ADMIN_FULL_ACCESS)
}
