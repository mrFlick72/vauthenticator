package com.vauthenticator.server.management.init

import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class TenantSetUpEndPointTest {

    @RelaxedMockK
    lateinit var clientApplicationSetUpJob: ClientApplicationSetUpJob

    @RelaxedMockK
    lateinit var keySetUpJob: KeySetUpJob

    @RelaxedMockK
    lateinit var defaultPageSetUpJob: DefaultPageSetUpJob

    @Test
    fun `tenant setup bootstraps the pages, the first client apps, and the keys`() {
        val uut = TenantSetUpEndPoint(clientApplicationSetUpJob, keySetUpJob, defaultPageSetUpJob)

        uut.tenantInit()

        verify {
            defaultPageSetUpJob.execute()
            clientApplicationSetUpJob.execute()
            keySetUpJob.execute()
        }
    }
}
