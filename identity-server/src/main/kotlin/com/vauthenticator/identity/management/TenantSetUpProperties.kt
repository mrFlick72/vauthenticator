package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.AdminAccount
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import org.springframework.boot.context.properties.ConfigurationProperties

/** What the Tenant Setup creates the first Administrator from. Every value has a default for local use. */
@ConfigurationProperties("tenant-setup")
data class TenantSetUpProperties(
    val adminAccount: AdminAccountProperties = AdminAccountProperties()
)

data class AdminAccountProperties(
    val email: String = "admin@email.com",
    val password: String = "secret!",
    val firstName: String = "Admin",
    val lastName: String = "",
    val birthDate: String? = null,
    val phone: String? = null,
    val locale: String? = null
) {
    fun toAdminAccount() = AdminAccount(
        email = email,
        password = password,
        firstName = firstName,
        lastName = lastName,
        birthDate = birthDate?.let { Date.isoDateFor(it) ?: throw invalid("birth-date", it, "a yyyy-MM-dd date") },
        phone = phone?.let { Phone.phoneFor(it) ?: throw invalid("phone", it, "a phone number such as +39 333 1234567") },
        locale = locale?.let { UserLocale.localeFrom(it) ?: throw invalid("locale", it, "a language tag such as it-IT") }
    )

    // it holds the password
    override fun toString(): String = "AdminAccountProperties(*****)"

    private fun invalid(property: String, value: String, expected: String) =
        InvalidTenantSetUpPropertyException("tenant-setup.admin-account.$property is not $expected: $value")
}

class InvalidTenantSetUpPropertyException(message: String) : RuntimeException(message)
