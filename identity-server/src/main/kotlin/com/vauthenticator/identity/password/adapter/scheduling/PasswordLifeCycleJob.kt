package com.vauthenticator.identity.password.adapter.scheduling

import com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules
import org.springframework.scheduling.annotation.Scheduled

// no coordination: every replica of the server evaluates the rules
class PasswordLifeCycleJob(private val evaluatePasswordLifeCycleRules: EvaluatePasswordLifeCycleRules) {

    @Scheduled(cron = "\${password.password-life-cycle.cron:0 0 * * * *}")
    fun run() {
        evaluatePasswordLifeCycleRules.execute()
    }
}
