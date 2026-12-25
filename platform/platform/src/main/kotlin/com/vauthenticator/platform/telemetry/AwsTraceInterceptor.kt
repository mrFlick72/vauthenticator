package com.vauthenticator.platform.telemetry

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import software.amazon.awssdk.core.interceptor.Context
import software.amazon.awssdk.core.interceptor.ExecutionAttribute
import software.amazon.awssdk.core.interceptor.ExecutionAttributes
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor
import software.amazon.awssdk.core.interceptor.SdkExecutionAttribute

private val CALL = ExecutionAttribute<Observation>("vauthenticator.call")

/**
 * Observes the calls of an AWS client, its retries included. A server adds it to each client it builds. Only the
 * service and the operation are recorded: a request can hold a phone number, a message or a document's name.
 */
class AwsTraceInterceptor(private val registry: ObservationRegistry) : ExecutionInterceptor {

    override fun beforeExecution(context: Context.BeforeExecution, attributes: ExecutionAttributes) {
        val service = attributes.getAttribute(SdkExecutionAttribute.SERVICE_NAME)
        val operation = attributes.getAttribute(SdkExecutionAttribute.OPERATION_NAME)
        attributes.putAttribute(
            CALL,
            outgoingCall(registry, "aws.call", "$service $operation", "AWS $service")
                .lowCardinalityKeyValue("aws.service", service)
                .lowCardinalityKeyValue("aws.operation", operation)
                .start()
        )
    }

    override fun afterExecution(context: Context.AfterExecution, attributes: ExecutionAttributes) {
        attributes.getAttribute(CALL)?.stop()
    }

    override fun onExecutionFailure(context: Context.FailedExecution, attributes: ExecutionAttributes) {
        attributes.getAttribute(CALL)?.error(context.exception())?.stop()
    }
}
