package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.CreateFirstAdministrator
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class TenantSetUpEndPointTest {

    @RelaxedMockK
    lateinit var createFirstAdministrator: CreateFirstAdministrator

    @Test
    fun `tenant setup creates the first administrator`() {
        val response = TenantSetUpEndPoint(createFirstAdministrator).tenantInit()

        verify { createFirstAdministrator.execute() }
        assertThat(response.statusCode.value()).isEqualTo(204)
    }
}
