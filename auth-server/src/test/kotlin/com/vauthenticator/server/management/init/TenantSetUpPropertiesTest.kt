package com.vauthenticator.server.management.init

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class TenantSetUpPropertiesTest {

    @Test
    fun `with nothing set the management-ui URLs are the local defaults`() {
        val properties = TenantSetUpProperties()

        assertThat(properties.managementUi.toManagementUiUris()).isEqualTo(
            ManagementUiUris(
                "http://local.management.vauthenticator.com:8085/callback",
                "http://local.management.vauthenticator.com:8085",
                "http://local.management.vauthenticator.com:8085/secure/admin/index",
                "http://local.management.vauthenticator.com:8085/logout"
            )
        )
    }
}
