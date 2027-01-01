package com.vauthenticator.server.management

import com.vauthenticator.platform.document.adapter.FileSystemDocumentRepository
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.KeyStorage
import com.vauthenticator.server.management.init.ClientApplicationSetUpJob
import com.vauthenticator.server.management.init.TenantSetUpEndPoint
import com.vauthenticator.server.management.init.TenantSetUpProperties
import com.vauthenticator.server.oauth2.clientapp.ClientApplicationRepositoryConfig
import com.vauthenticator.server.page.PageConfig
import com.vauthenticator.server.page.domain.Page
import com.vauthenticator.server.page.domain.PageDocumentType
import com.vauthenticator.server.page.domain.PageLocation
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.RepositoryConfigContextRunner.aRepositoryConfigContextRunner
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.security.core.context.SecurityContextHolder
import java.nio.file.Path

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TenantSetUpProperties::class)
class TenantSetUpPropertiesConfig

class TenantInitConfigTest {

    @TempDir
    lateinit var documentBasePath: Path

    private val documentRepository by lazy { FileSystemDocumentRepository(documentBasePath.toString()) }

    private val contextRunner get() = aRepositoryConfigContextRunner(
        ClientApplicationRepositoryConfig::class.java,
        TenantInitConfig::class.java,
        PageConfig::class.java,
        TenantSetUpPropertiesConfig::class.java
    )
        .withPropertyValues("key.master-key.id=a-master-key")
        .withBean(VAuthenticatorPasswordEncoder::class.java, { mockk<VAuthenticatorPasswordEncoder>(relaxed = true) })
        .withBean(KeyStorage::class.java, { mockk<KeyStorage>(relaxed = true) })
        .withBean(KeyRepository::class.java, { mockk<KeyRepository>(relaxed = true) })
        .withBean(DocumentRepository::class.java, { documentRepository })

    @Test
    fun `tenant setup creates the first client apps without a caller`() {
        SecurityContextHolder.clearContext()

        contextRunner.run { context ->
            assertThat(context).hasNotFailed()

            context.getBean(ClientApplicationSetUpJob::class.java).execute()
        }
    }

    @Test
    fun `tenant setup gives a new tenant the default pages and no templates, which are the communication server's`() {
        SecurityContextHolder.clearContext()

        contextRunner.run { context ->
            context.getBean(TenantSetUpEndPoint::class.java).tenantInit()

            listOf("email/templates/welcome.html", "sms/templates/mfa-challenge.txt").forEach {
                assertThat(documentBasePath.resolve(it)).doesNotExist()
            }
            val pageLocation = context.getBean(PageLocation::class.java)
            Page.entries.forEach {
                assertThat(
                    documentRepository.loadDocument(PageDocumentType.STATIC_ASSET.content, pageLocation.pathOf(it.bundle)).content
                ).isNotEmpty()
            }
        }
    }

    @Test
    fun `the tenant-setup properties set the management-ui URLs`() {
        contextRunner
            .withPropertyValues(
                "tenant-setup.management-ui.redirect-uri=https://ui.acme.io/callback",
                "tenant-setup.management-ui.allowed-origin=https://ui.acme.io",
                "tenant-setup.management-ui.post-logout-redirect-uri=https://ui.acme.io/secure/admin/index",
                "tenant-setup.management-ui.logout-uri=https://ui.acme.io/logout"
            )
            .run { context ->
                val properties = context.getBean(TenantSetUpProperties::class.java)

                with(properties.managementUi) {
                    assertThat(listOf(redirectUri, allowedOrigin, postLogoutRedirectUri, logoutUri)).containsExactly(
                        "https://ui.acme.io/callback", "https://ui.acme.io",
                        "https://ui.acme.io/secure/admin/index", "https://ui.acme.io/logout"
                    )
                }
            }
    }
}
