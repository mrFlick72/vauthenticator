package com.vauthenticator.platform.telemetry.autoconfigure

import com.vauthenticator.platform.telemetry.UntracedActuatorFilter
import io.micrometer.observation.ObservationRegistry
import jakarta.servlet.Filter
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextConfiguration
import org.springframework.boot.actuate.autoconfigure.web.ManagementContextType
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.core.Ordered

/** For an actuator on its own port, which has an application context of its own. */
@ManagementContextConfiguration(value = ManagementContextType.CHILD, proxyBeanMethods = false)
@ConditionalOnClass(Filter::class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class UntracedActuatorPortConfiguration {

    @Bean
    fun untracedActuatorFilter(registry: ObservationRegistry) =
        FilterRegistrationBean(UntracedActuatorFilter(registry)).apply { order = Ordered.HIGHEST_PRECEDENCE }
}
