package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.events.EventsDispatcher
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.WebApplicationContextRunner
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TenantSetUpProperties::class)
class TenantSetUpPropertiesConfig

class TenantSetUpConfigTest {

    // a web application with a management port of its own: where the endpoints exist
    private val contextRunner = WebApplicationContextRunner()
        .withPropertyValues("management.server.port=8081")
        .withUserConfiguration(TenantSetUpConfig::class.java, TenantSetUpPropertiesConfig::class.java)
        .withBean(RoleRepository::class.java, { mockk<RoleRepository>(relaxed = true) })
        .withBean(PasswordPolicy::class.java, { mockk<PasswordPolicy>(relaxed = true) })
        .withBean(PasswordHasher::class.java, { mockk<PasswordHasher>(relaxed = true) })
        .withBean(PasswordHistoryRepository::class.java, { mockk<PasswordHistoryRepository>(relaxed = true) })
        .withBean(AccountRepository::class.java, { mockk<AccountRepository>(relaxed = true) })
        .withBean(TicketRepository::class.java, { mockk<TicketRepository>(relaxed = true) })
        .withBean(EventsDispatcher::class.java, { mockk<EventsDispatcher<*>>(relaxed = true) })
        .withBean(Clock::class.java, { Clock.systemUTC() })

    @Test
    fun `the setup shares neither its administration nor the check built on it`() {
        contextRunner.run { context ->
            assertThat(context).hasSingleBean(TenantSetUpEndPoint::class.java)
            assertThat(context).doesNotHaveBean(Administration::class.java)
            assertThat(context).doesNotHaveBean(AccountAdministration::class.java)
        }
    }

    @Test
    fun `the tenant-setup properties set the admin account`() {
        contextRunner
            .withPropertyValues(
                "tenant-setup.admin-account.email=ops@acme.io",
                "tenant-setup.admin-account.password=S3cret!x",
                "tenant-setup.admin-account.first-name=Ops",
                "tenant-setup.admin-account.last-name=Team",
                "tenant-setup.admin-account.birth-date=1990-12-11",
                "tenant-setup.admin-account.phone=+39 333 1234567",
                "tenant-setup.admin-account.locale=it-IT"
            )
            .run { context ->
                with(context.getBean(TenantSetUpProperties::class.java).adminAccount) {
                    assertThat(listOf(email, password, firstName, lastName, birthDate, phone, locale)).containsExactly(
                        "ops@acme.io", "S3cret!x", "Ops", "Team", "1990-12-11", "+39 333 1234567", "it-IT"
                    )
                }
            }
    }

    @Test
    fun `an admin birth date that does not parse fails the startup naming the property`() {
        contextRunner
            .withPropertyValues("tenant-setup.admin-account.birth-date=11/12/1990")
            .run { context ->
                assertThat(context).hasFailed()
                assertThat(context.startupFailure).rootCause()
                    .isInstanceOf(InvalidTenantSetUpPropertyException::class.java)
                    .hasMessageContaining("tenant-setup.admin-account.birth-date")
            }
    }
}
