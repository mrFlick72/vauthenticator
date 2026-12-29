package com.vauthenticator.communication.management

import com.vauthenticator.communication.domain.template.SetUpDefaultTemplates
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus

class TenantSetUpEndPointTest {

    private val setUpDefaultTemplates = mockk<SetUpDefaultTemplates>()

    @Test
    fun `the tenant setup sets up the Default Templates`() {
        every { setUpDefaultTemplates.execute() } just runs

        assertThat(TenantSetUpEndPoint(setUpDefaultTemplates).tenantInit().statusCode).isEqualTo(HttpStatus.NO_CONTENT)

        verify(exactly = 1) { setUpDefaultTemplates.execute() }
    }
}
