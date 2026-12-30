package com.vauthenticator.communication

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.io.path.readText

/** The image names methods of this server by their full name: moving one without the image loses its span silently. */
class ApplicationImageTest {

    @Test
    fun `every method the OpenTelemetry agent is told to trace exists`() {
        val methodsInclude = Regex("""OTEL_INSTRUMENTATION_METHODS_INCLUDE=(\S+)""")
            .find(Path.of("application.Dockerfile").readText())!!.groupValues[1]
        val traced = Regex("""([\w.]+)\[([\w,]+)]""").findAll(methodsInclude)
            .flatMap { entry -> entry.groupValues[2].split(",").map { entry.groupValues[1] to it } }
            .toList()

        assertThat(traced).isNotEmpty
        assertThat(traced).allSatisfy { (className, method) ->
            assertThat(Class.forName(className).declaredMethods.map { it.name }).contains(method)
        }
    }
}
