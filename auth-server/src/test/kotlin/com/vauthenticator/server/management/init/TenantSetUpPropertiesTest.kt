package com.vauthenticator.server.management.init

import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class TenantSetUpPropertiesTest {

    @Test
    fun `with nothing set the admin account and the management-ui URLs are the local defaults`() {
        val properties = TenantSetUpProperties()

        assertThat(properties.adminAccount.toAdminAccount())
            .isEqualTo(AdminAccount("admin@email.com", "secret!", "Admin", "", null, null, null))
        assertThat(properties.managementUi.toManagementUiUris()).isEqualTo(
            ManagementUiUris(
                "http://local.management.vauthenticator.com:8085/callback",
                "http://local.management.vauthenticator.com:8085",
                "http://local.management.vauthenticator.com:8085/secure/admin/index",
                "http://local.management.vauthenticator.com:8085/logout"
            )
        )
    }

    @Test
    fun `the admin account properties are parsed with the account API formats`() {
        val adminAccount = AdminAccountProperties(
            email = "ops@acme.io",
            password = "S3cret!x",
            firstName = "Ops",
            lastName = "Team",
            birthDate = "1990-12-11",
            phone = "+39 333 1234567",
            locale = "it-IT"
        ).toAdminAccount()

        assertThat(adminAccount).isEqualTo(
            AdminAccount(
                "ops@acme.io", "S3cret!x", "Ops", "Team",
                Date.isoDateFor("1990-12-11"), Phone.phoneFor("+39 333 1234567"), UserLocale.localeFrom("it-IT")
            )
        )
    }

    @ParameterizedTest
    @CsvSource(
        "birth-date, 11/12/1990",
        "phone, 3331234567",
        "locale, %%"
    )
    fun `a birth date, phone or locale that does not parse is refused naming the property`(property: String, value: String) {
        val properties = when (property) {
            "birth-date" -> AdminAccountProperties(birthDate = value)
            "phone" -> AdminAccountProperties(phone = value)
            else -> AdminAccountProperties(locale = value)
        }

        val exception = assertThrows<InvalidTenantSetUpPropertyException> { properties.toAdminAccount() }

        assertThat(exception.message).contains("tenant-setup.admin-account.$property").contains(value)
    }
}
