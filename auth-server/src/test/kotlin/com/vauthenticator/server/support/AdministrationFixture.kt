package com.vauthenticator.server.support

import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationAdministration
import com.vauthenticator.server.role.domain.Administration

object AdministrationFixture {

    val anAdministrator: Administration = object : Administration {
        override fun isAdministrator() = true
    }

    val notAnAdministrator: Administration = object : Administration {
        override fun isAdministrator() = false
    }

    fun clientApplicationAdministrationFor(caller: Administration) = ClientApplicationAdministration(caller)
}
