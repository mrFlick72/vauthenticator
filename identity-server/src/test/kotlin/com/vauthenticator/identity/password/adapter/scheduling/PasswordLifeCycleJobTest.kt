package com.vauthenticator.identity.password.adapter.scheduling

import com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Test

class PasswordLifeCycleJobTest {

    @Test
    fun `a run evaluates the rules`() {
        val evaluatePasswordLifeCycleRules = mockk<EvaluatePasswordLifeCycleRules>()
        every { evaluatePasswordLifeCycleRules.execute() } just runs

        PasswordLifeCycleJob(evaluatePasswordLifeCycleRules).run()

        verify(exactly = 1) { evaluatePasswordLifeCycleRules.execute() }
    }
}
