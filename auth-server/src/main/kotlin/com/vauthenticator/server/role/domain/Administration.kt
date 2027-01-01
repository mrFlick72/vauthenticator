package com.vauthenticator.server.role.domain

/** The role of an account holder who is an Administrator, as the identity server names it. */
const val ADMINISTRATOR_ROLE = "VAUTHENTICATOR_ADMIN"

/**
 * Only an Administrator can give a client app the Full-Access Scope, or take it away (ADR 0017).
 * Who the caller is, and whether it is an Administrator, is up to the adapter.
 *
 * Not a `fun interface`: a lambda would compile to no class, and `AdministrationArchitectureTest` could not see an
 * implementation written as one.
 */
interface Administration {

    fun isAdministrator(): Boolean

    /**
     * @throws AdministrationRequiredException when the caller is not an Administrator
     */
    fun requireAdministrator() {
        if (!isAdministrator()) {
            throw AdministrationRequiredException("only an administrator can do this")
        }
    }
}

class AdministrationRequiredException(message: String) : RuntimeException(message)
