package com.vauthenticator.server.management.init

import org.springframework.boot.context.properties.ConfigurationProperties

private const val LOCAL_MANAGEMENT_UI = "http://local.management.vauthenticator.com:8085"

/**
 * What the tenant setup registers: where the management UI is served from and the secret of the communication
 * server's client app. Every value defaults to the local environment's (`local/readme.md`).
 */
@ConfigurationProperties("tenant-setup")
data class TenantSetUpProperties(
    val managementUi: ManagementUiProperties = ManagementUiProperties(),
    val communicationServer: CommunicationServerProperties = CommunicationServerProperties()
)

/** The secret the communication server presents as the `vauthenticator-communication-server` client app. */
data class CommunicationServerProperties(val clientSecret: String = "secret")

data class ManagementUiProperties(
    val redirectUri: String = "$LOCAL_MANAGEMENT_UI/callback",
    val allowedOrigin: String = LOCAL_MANAGEMENT_UI,
    val postLogoutRedirectUri: String = "$LOCAL_MANAGEMENT_UI/secure/admin/index",
    val logoutUri: String = "$LOCAL_MANAGEMENT_UI/logout"
) {
    fun toManagementUiUris() = ManagementUiUris(redirectUri, allowedOrigin, postLogoutRedirectUri, logoutUri)
}
