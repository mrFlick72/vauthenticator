package com.vauthenticator.platform.telemetry

import com.sun.net.httpserver.HttpServer
import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.S3Exception
import java.net.InetSocketAddress
import java.net.URI

private const val SECRET = "a-secret-name"

class AwsTraceInterceptorTest {

    private val s3 = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var status = 200

    @BeforeEach
    fun startS3() {
        s3.createContext("/") { exchange ->
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        s3.start()
    }

    @AfterEach
    fun stopS3() = s3.stop(0)

    @Test
    fun `a call to AWS is a span of the request that makes it, naming the service and the operation only`() {
        ApplicationContextRunner().withTelemetry().run { context ->
            val registry = context.getBean(ObservationRegistry::class.java)
            Observation.createNotStarted("a request", registry).observe { s3Client(registry).delete() }

            val spans = context.exportedSpans()
            val request = spans.single { it.name == "a request" }
            val call = spans.single { it != request }
            assertThat(call.name).isEqualTo("S3 DeleteObject")
            assertThat(call.kind).isEqualTo(SpanKind.CLIENT)
            assertThat(call.parentSpanId).isEqualTo(request.spanId)
            assertThat(call.attributes.asMap().mapKeys { it.key.key }).isEqualTo(
                mapOf("aws.service" to "S3", "aws.operation" to "DeleteObject", "peer.service" to "AWS S3")
            )
            assertThat(call.toString()).doesNotContain(SECRET)
        }
    }

    @Test
    fun `a refused call is a failed span`() {
        status = 403
        ApplicationContextRunner().withTelemetry().run { context ->
            val client = s3Client(context.getBean(ObservationRegistry::class.java))
            assertThatThrownBy { client.delete() }.isInstanceOf(S3Exception::class.java)

            val call = context.exportedSpans().single()
            assertThat(call.status.statusCode).isEqualTo(StatusCode.ERROR)
            assertThat(call.toString()).doesNotContain(SECRET)
        }
    }

    private fun S3Client.delete() = deleteObject { it.bucket("a-bucket").key(SECRET) }

    private fun s3Client(registry: ObservationRegistry) = S3Client.builder()
        .region(Region.EU_CENTRAL_1)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("id", "key")))
        .endpointOverride(URI("http://127.0.0.1:${s3.address.port}"))
        .forcePathStyle(true)
        .overrideConfiguration { it.addExecutionInterceptor(AwsTraceInterceptor(registry)) }
        .build()
}
