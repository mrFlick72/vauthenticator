package com.vauthenticator.communication.config

import com.vauthenticator.platform.telemetry.AwsTraceInterceptor
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider
import software.amazon.awssdk.auth.credentials.WebIdentityTokenFileCredentialsProvider
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.sns.SnsClient
import java.net.URI

/**
 * Only the AWS clients this server uses: SNS for SMS, and S3 only when the templates are stored there. The
 * credential switches are the authorization server's, so one set of chart values configures both.
 */
@Configuration(proxyBeanMethods = false)
class AwsConfig {

    @Bean("awsCredentialsProvider")
    @ConditionalOnProperty("iamUserAwsCredentialsProvider", havingValue = "true")
    fun iamUserAwsCredentialsProvider(): AwsCredentialsProvider = EnvironmentVariableCredentialsProvider.create()

    @Bean("awsCredentialsProvider")
    @ConditionalOnProperty("iamServiceAccountAwsCredentialsProvider", havingValue = "true")
    fun iamServiceAccountAwsCredentialsProvider(): AwsCredentialsProvider =
        WebIdentityTokenFileCredentialsProvider.builder().build()

    @Bean("awsCredentialsProvider")
    @ConditionalOnMissingBean(AwsCredentialsProvider::class)
    fun defaultAwsCredentialsProvider(): AwsCredentialsProvider = DefaultCredentialsProvider.builder().build()

    @Bean
    fun snsClient(
        awsCredentialsProvider: AwsCredentialsProvider,
        awsTraceInterceptor: AwsTraceInterceptor,
        @Value("\${aws.sns.endpointOverride:}") endpointOverride: String
    ): SnsClient = SnsClient.builder().credentialsProvider(awsCredentialsProvider)
        .overrideConfiguration { it.addExecutionInterceptor(awsTraceInterceptor) }
        .applyMutation { it.endpointOverrideIfSet(endpointOverride) }
        .build()

    @Bean
    @ConditionalOnProperty("document.engine", havingValue = "s3")
    fun s3Client(
        awsCredentialsProvider: AwsCredentialsProvider,
        awsTraceInterceptor: AwsTraceInterceptor,
        @Value("\${aws.s3.endpointOverride:}") endpointOverride: String
    ): S3Client = S3Client.builder().credentialsProvider(awsCredentialsProvider)
        .overrideConfiguration { it.addExecutionInterceptor(awsTraceInterceptor) }
        .applyMutation { it.endpointOverrideIfSet(endpointOverride) }
        .build()

    private fun AwsClientBuilder<*, *>.endpointOverrideIfSet(endpointOverride: String) {
        if (endpointOverride.isNotBlank()) endpointOverride(URI.create(endpointOverride))
    }
}
