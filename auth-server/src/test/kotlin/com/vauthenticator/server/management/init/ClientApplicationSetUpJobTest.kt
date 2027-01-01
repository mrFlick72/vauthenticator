package com.vauthenticator.server.management.init

import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.ADMIN_FULL_ACCESS
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.AdministrationFixture.anAdministrator
import com.vauthenticator.server.support.AdministrationFixture.clientApplicationAdministrationFor
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class ClientApplicationSetUpJobTest {

    @RelaxedMockK
    lateinit var clientApplicationRepository: ClientApplicationRepository

    @RelaxedMockK
    lateinit var passwordEncoder: VAuthenticatorPasswordEncoder

    @Test
    fun `the management-ui client app has the URLs given and the admin app is unchanged`() {
        val uris = ManagementUiUris(
            redirectUri = "https://ui.acme.io/callback",
            allowedOrigin = "https://ui.acme.io",
            postLogoutRedirectUri = "https://ui.acme.io/secure/admin/index",
            logoutUri = "https://ui.acme.io/logout"
        )
        val saved = mutableListOf<ClientApplication>()

        ClientApplicationSetUpJob(clientApplicationRepository, clientApplicationAdministrationFor(anAdministrator), passwordEncoder, uris, "a-secret").execute()

        verify(exactly = 3) { clientApplicationRepository.save(capture(saved)) }
        val managementUi = saved.single { it.clientAppId == ClientAppId("vauthenticator-management-ui") }
        assertThat(managementUi.webServerRedirectUri).isEqualTo(CallbackUri("https://ui.acme.io/callback"))
        assertThat(managementUi.allowedOrigins).isEqualTo(AllowedOrigins(setOf(AllowedOrigin("https://ui.acme.io"))))
        assertThat(managementUi.postLogoutRedirectUri).isEqualTo(PostLogoutRedirectUri("https://ui.acme.io/secure/admin/index"))
        assertThat(managementUi.logoutUri).isEqualTo(LogoutUri("https://ui.acme.io/logout"))
        val admin = saved.single { it.clientAppId == ClientAppId("admin") }
        assertThat(admin.scopes).isEqualTo(Scopes.from(ADMIN_FULL_ACCESS))
    }

    @Test
    fun `the communication server's client app only reads accounts, with the secret given`() {
        every { passwordEncoder.encode("a-secret") } returns "encoded-secret"
        val saved = mutableListOf<ClientApplication>()

        ClientApplicationSetUpJob(clientApplicationRepository, clientApplicationAdministrationFor(anAdministrator), passwordEncoder, ManagementUiProperties().toManagementUiUris(), "a-secret").execute()

        verify(exactly = 3) { clientApplicationRepository.save(capture(saved)) }
        val communicationServer = saved.single { it.clientAppId == ClientAppId("vauthenticator-communication-server") }
        assertThat(communicationServer.scopes).isEqualTo(Scopes.from(Scope.READ_ACCOUNT))
        assertThat(communicationServer.authorizedGrantTypes).isEqualTo(AuthorizedGrantTypes.from(AuthorizedGrantType.CLIENT_CREDENTIALS))
        assertThat(communicationServer.secret).isEqualTo(Secret("encoded-secret"))
    }
}
