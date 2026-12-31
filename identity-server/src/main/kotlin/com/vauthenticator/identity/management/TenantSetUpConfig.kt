package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.CreateFirstAdministrator
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.boot.actuate.autoconfigure.web.server.ConditionalOnManagementPort
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * The Tenant Setup creates the first Administrator with no caller (`auth-server/docs/adr/0017`). Private to this file,
 * and never a bean: nothing else can be wired on it, and `AdministrationArchitectureTest` fails the build if anything
 * else decides who is an Administrator.
 */
private object TenantSetUpAdministration : Administration {
    override fun isAdministrator() = true
}

@Configuration(proxyBeanMethods = false)
class TenantSetUpConfig {

    @Bean
    fun createFirstAdministrator(
        tenantSetUpProperties: TenantSetUpProperties,
        roleRepository: RoleRepository,
        passwordPolicy: PasswordPolicy,
        passwordHasher: PasswordHasher,
        passwordHistoryRepository: PasswordHistoryRepository,
        accountRepository: AccountRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = CreateFirstAdministrator(
        // read here: a value that does not parse stops the startup
        tenantSetUpProperties.adminAccount.toAdminAccount(),
        roleRepository,
        passwordPolicy,
        passwordHasher,
        passwordHistoryRepository,
        accountRepository,
        AccountAdministration(TenantSetUpAdministration),
        eventsDispatcher,
        clock
    )

    // the actuator has no authentication: these two exist only on a port of its own
    @Bean
    @ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
    fun tenantSetUpEndPoint(createFirstAdministrator: CreateFirstAdministrator) =
        TenantSetUpEndPoint(createFirstAdministrator)

    @Bean
    @ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
    fun ticketCleanUpEndPoint(ticketRepository: TicketRepository) = TicketCleanUpEndPoint(ticketRepository)
}
