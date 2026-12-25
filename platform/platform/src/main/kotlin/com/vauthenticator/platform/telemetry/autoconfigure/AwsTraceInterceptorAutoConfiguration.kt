package com.vauthenticator.platform.telemetry.autoconfigure

import com.vauthenticator.platform.telemetry.AwsTraceInterceptor
import io.micrometer.observation.ObservationRegistry
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration
import org.springframework.context.annotation.Bean
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor

/** Only for a server that brings the AWS SDK. */
@AutoConfiguration(after = [ObservationAutoConfiguration::class])
@ConditionalOnClass(ExecutionInterceptor::class)
class AwsTraceInterceptorAutoConfiguration {

    @Bean
    fun awsTraceInterceptor(registry: ObservationRegistry) = AwsTraceInterceptor(registry)
}
