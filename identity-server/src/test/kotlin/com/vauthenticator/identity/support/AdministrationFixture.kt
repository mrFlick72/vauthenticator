package com.vauthenticator.identity.support

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.role.domain.Administration

object AdministrationFixture {

    val anAdministrator: Administration = object : Administration {
        override fun isAdministrator() = true
    }

    val notAnAdministrator: Administration = object : Administration {
        override fun isAdministrator() = false
    }

    fun accountAdministrationFor(caller: Administration) = AccountAdministration(caller)
}
