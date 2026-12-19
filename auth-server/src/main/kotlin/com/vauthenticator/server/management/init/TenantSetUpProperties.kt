package com.vauthenticator.server.management.init

import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import org.springframework.boot.context.properties.ConfigurationProperties

private const val LOCAL_MANAGEMENT_UI = "http://local.management.vauthenticator.com:8085"

/**
 * What the tenant setup creates: the first Administrator, where the management UI is served from and the secret of
 * the communication server's client app. Every value defaults to the local environment's (`local/readme.md`).
 */
@ConfigurationProperties("tenant-setup")
data class TenantSetUpProperties(
    val adminAccount: AdminAccountProperties = AdminAccountProperties(),
    val managementUi: ManagementUiProperties = ManagementUiProperties(),
    val communicationServer: CommunicationServerProperties = CommunicationServerProperties()
)

/** The secret the communication server presents as the `vauthenticator-communication-server` client app. */
data class CommunicationServerProperties(val clientSecret: String = "secret")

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

    private fun invalid(property: String, value: String, expected: String) =
        InvalidTenantSetUpPropertyException("tenant-setup.admin-account.$property is not $expected: $value")
}

data class ManagementUiProperties(
    val redirectUri: String = "$LOCAL_MANAGEMENT_UI/callback",
    val allowedOrigin: String = LOCAL_MANAGEMENT_UI,
    val postLogoutRedirectUri: String = "$LOCAL_MANAGEMENT_UI/secure/admin/index",
    val logoutUri: String = "$LOCAL_MANAGEMENT_UI/logout"
) {
    fun toManagementUiUris() = ManagementUiUris(redirectUri, allowedOrigin, postLogoutRedirectUri, logoutUri)
}

class InvalidTenantSetUpPropertyException(message: String) : RuntimeException(message)
