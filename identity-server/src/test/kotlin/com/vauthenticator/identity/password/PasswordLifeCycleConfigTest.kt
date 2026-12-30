package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.platform.events.EventsDispatcher
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.config.CronTask
import org.springframework.scheduling.config.ScheduledTaskHolder
import java.time.Clock
import java.util.function.Supplier

/** Looks at what is scheduled, never waits for it to run. */
class PasswordLifeCycleConfigTest {

    private val contextRunner = ApplicationContextRunner()
        .withBean(JdbcClient::class.java, Supplier { JdbcUtils.jdbcClient })
        .withBean(Clock::class.java, Supplier { Clock.systemUTC() })
        .withBean(AccountRepository::class.java, Supplier { mockk<AccountRepository>() })
        .withBean(AccountAdministration::class.java, Supplier { mockk<AccountAdministration>() })
        .withBean(EventsDispatcher::class.java, Supplier { RecordingEventsDispatcher() })
        .withUserConfiguration(PasswordLifeCycleConfig::class.java)

    private fun scheduledCrons(vararg properties: String, check: (List<String>) -> Unit) {
        contextRunner.withPropertyValues(*properties).run { context ->
            check(
                context.getBeansOfType(ScheduledTaskHolder::class.java).values
                    .flatMap { it.scheduledTasks }
                    .map { (it.task as CronTask).expression }
            )
        }
    }

    @Test
    fun `the rules are evaluated every hour by default`() {
        scheduledCrons { assertThat(it).containsExactly("0 0 * * * *") }
    }

    @Test
    fun `the schedule of the evaluation is configurable`() {
        scheduledCrons("password.password-life-cycle.cron=0 */5 * * * *") {
            assertThat(it).containsExactly("0 */5 * * * *")
        }
    }
}
