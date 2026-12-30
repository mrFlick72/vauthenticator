package com.vauthenticator.identity.account.domain

import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.Role

/**
 * Only an Administrator gives an account the Administrator Role, or takes it away (`auth-server/docs/adr/0017`), and
 * only an Administrator manages an Administrator account (`auth-server/docs/adr/0018`).
 * Every writer of accounts calls it before writing; `AdministrationArchitectureTest` fails the build otherwise.
 */
class AccountAdministration(private val administration: Administration) {

    fun checkSave(stored: Account?, requested: Account) {
        if (isAdministrator(stored) != isAdministrator(requested)) {
            administration.requireAdministrator()
        }
    }

    // only the new account counts: comparing it with a stored one would tell a signup whether its username
    // belongs to an Administrator, and creating over an existing account fails anyway
    fun checkCreate(requested: Account) {
        if (isAdministrator(requested)) {
            administration.requireAdministrator()
        }
    }

    // for admin operations on someone else's account, not for the account holder's own flows
    fun checkManage(stored: Account) {
        if (isAdministrator(stored)) {
            administration.requireAdministrator()
        }
    }

    private fun isAdministrator(account: Account?) =
        account?.authorities.orEmpty().contains(Role.adminRole().name)
}
