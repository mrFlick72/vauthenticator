package com.vauthenticator.server.account.domain.signup

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.SignUpEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.Password
import com.vauthenticator.server.password.domain.PasswordPolicy
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.Role
import java.time.Instant

open class SignUpUse(
    private val passwordPolicy: PasswordPolicy,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val vAuthenticatorPasswordEncoder: VAuthenticatorPasswordEncoder,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>
) {
    open fun execute(clientAppId: ClientAppId, account: Account) {
        passwordPolicy.accept(account.email, account.password)
        val encodedPassword = vAuthenticatorPasswordEncoder.encode(account.password)
        val registeredAccount = account.copy(
            authorities = account.authorities + setOf(Role.defaultRole().name),
            password = encodedPassword
        )
        accountAdministration.checkCreate(registeredAccount)
        accountRepository.create(registeredAccount)

        eventsDispatcher.dispatch(
            SignUpEvent(
                Email(account.email),
                clientAppId,
                Instant.now(),
                SignedUpAccount(registeredAccount.profile(), Password(encodedPassword))
            )
        )
    }
}