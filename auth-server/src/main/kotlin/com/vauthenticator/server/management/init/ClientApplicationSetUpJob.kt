package com.vauthenticator.server.management.init

import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.oauth2.clientapp.domain.AuthorizedGrantType.*
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.ADMIN_FULL_ACCESS
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.AVAILABLE_SCOPES
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.EMAIL
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.MFA_ALWAYS
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.OPEN_ID
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.PROFILE
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.READ_ACCOUNT
import com.vauthenticator.server.oauth2.clientapp.domain.WithPkce.Companion.disabled
import com.vauthenticator.server.oauth2.clientapp.domain.WithPkce.Companion.enabled
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder

/** Where the management UI the tenant setup registers is served from. */
data class ManagementUiUris(
    val redirectUri: String,
    val allowedOrigin: String,
    val postLogoutRedirectUri: String,
    val logoutUri: String
)

const val COMMUNICATION_SERVER_CLIENT_APP = "vauthenticator-communication-server"

class ClientApplicationSetUpJob(
    private val clientApplicationRepository: ClientApplicationRepository,
    private val clientApplicationAdministration: ClientApplicationAdministration,
    private val passwordEncoder: VAuthenticatorPasswordEncoder,
    private val managementUiUris: ManagementUiUris,
    private val communicationServerClientSecret: String
) {
    fun execute() {
        save(m2mDefaultAdminClientApp())
        save(managementUIDefaultClientApp())
        save(communicationServerClientApp())
    }

    private fun save(clientApplication: ClientApplication) {
        clientApplicationAdministration.checkSave(null, clientApplication)
        clientApplicationRepository.save(clientApplication)
    }

    // the communication server reads an account to resend its welcome email (root docs/adr/0003): reading only
    private fun communicationServerClientApp() = ClientApplication(
        clientAppId = ClientAppId(COMMUNICATION_SERVER_CLIENT_APP),
        clientAppName = ClientAppName(COMMUNICATION_SERVER_CLIENT_APP),
        secret = Secret(passwordEncoder.encode(communicationServerClientSecret)),
        scopes = Scopes.from(READ_ACCOUNT),
        withPkce = disabled,
        authorizedGrantTypes = AuthorizedGrantTypes.from(CLIENT_CREDENTIALS),
        allowedOrigins = AllowedOrigins.empty(),
        webServerRedirectUri = CallbackUri(""),
        accessTokenValidity = TokenTimeToLive(3600),
        refreshTokenValidity = TokenTimeToLive(3600),
        additionalInformation = emptyMap(),
        autoApprove = AutoApprove.approve,
        postLogoutRedirectUri = PostLogoutRedirectUri(""),
        logoutUri = LogoutUri("")
    )

    private fun managementUIDefaultClientApp() = ClientApplication(
        clientAppId = ClientAppId("vauthenticator-management-ui"),
        clientAppName = ClientAppName("vauthenticator-management-ui"),
        confidential = false,
        secret = Secret(""),
        scopes = Scopes.from(OPEN_ID, EMAIL, PROFILE),
        withPkce = enabled,
        authorizedGrantTypes = AuthorizedGrantTypes.from(AUTHORIZATION_CODE),
        webServerRedirectUri = CallbackUri(managementUiUris.redirectUri),
        allowedOrigins = AllowedOrigins(setOf(AllowedOrigin(managementUiUris.allowedOrigin))),
        accessTokenValidity = TokenTimeToLive(3600),
        refreshTokenValidity = TokenTimeToLive(3600),
        additionalInformation = emptyMap(),
        autoApprove = AutoApprove.approve,
        postLogoutRedirectUri = PostLogoutRedirectUri(managementUiUris.postLogoutRedirectUri),
        logoutUri = LogoutUri(managementUiUris.logoutUri),
    )

    private fun m2mDefaultAdminClientApp() = ClientApplication(
        clientAppId = ClientAppId("admin"),
        clientAppName = ClientAppName("admin"),
        secret = Secret(passwordEncoder.encode("secret")),
        scopes = Scopes.from(ADMIN_FULL_ACCESS),
        withPkce = disabled,
        authorizedGrantTypes = AuthorizedGrantTypes.from(CLIENT_CREDENTIALS),
        allowedOrigins = AllowedOrigins.empty(),
        webServerRedirectUri = CallbackUri(""),
        accessTokenValidity = TokenTimeToLive(3600),
        refreshTokenValidity = TokenTimeToLive(3600),
        additionalInformation = emptyMap(),
        autoApprove = AutoApprove.approve,
        postLogoutRedirectUri = PostLogoutRedirectUri(""),
        logoutUri = LogoutUri("")
    )
}