package com.vauthenticator.server.management.init

import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.role.domain.RoleRepository
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.slot
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class AccountSetUpJobTest {

    @RelaxedMockK
    lateinit var roleRepository: RoleRepository

    @RelaxedMockK
    lateinit var signUpUse: SignUpUse

    @Test
    fun `the admin account is the one given, with the email as username`() {
        val adminAccount = AdminAccount(
            email = "ops@acme.io",
            password = "S3cret!x",
            firstName = "Ops",
            lastName = "Team",
            birthDate = Date.isoDateFor("1990-12-11"),
            phone = Phone.phoneFor("+39 333 1234567"),
            locale = UserLocale.localeFrom("it-IT")
        )
        val created = slot<Account>()

        AccountSetUpJob(roleRepository, signUpUse, adminAccount).execute()

        verify { signUpUse.execute(ClientAppId("admin"), capture(created)) }
        with(created.captured) {
            assertThat(username).isEqualTo("ops@acme.io")
            assertThat(email).isEqualTo("ops@acme.io")
            assertThat(password).isEqualTo("S3cret!x")
            assertThat(firstName).isEqualTo("Ops")
            assertThat(lastName).isEqualTo("Team")
            assertThat(birthDate).isEqualTo(Date.isoDateFor("1990-12-11"))
            assertThat(phone).isEqualTo(Phone.phoneFor("+39 333 1234567"))
            assertThat(locale).isEqualTo(UserLocale.localeFrom("it-IT"))
            assertThat(authorities).isEqualTo(setOf("ROLE_USER", "VAUTHENTICATOR_ADMIN"))
            assertThat(emailVerified).isTrue()
            assertThat(mandatoryAction).isEqualTo(AccountMandatoryAction.NO_ACTION)
        }
        verify {
            roleRepository.save(Role("ROLE_USER", "Generic user role"))
            roleRepository.save(Role("VAUTHENTICATOR_ADMIN", "VAuthenticator admin role"))
        }
    }
}
