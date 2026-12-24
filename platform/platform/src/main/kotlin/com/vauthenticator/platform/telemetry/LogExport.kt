package com.vauthenticator.platform.telemetry

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.InitializingBean

/**
 * Sends what the server logs to the collector too, as it is written: message, level, exception and trace id. It is
 * added to the running Logback, not to a configuration file, so a server's or an adopter's own logging stays as it is.
 * What is logged before the application context builds this bean, or once it closes, is only in the server's own output.
 */
class LogExport(private val logback: LoggerContext, private val openTelemetry: OpenTelemetry) :
    InitializingBean, DisposableBean {

    private val appender = OpenTelemetryAppender()
    private val root get() = logback.getLogger(Logger.ROOT_LOGGER_NAME)

    override fun afterPropertiesSet() {
        appender.name = "vauthenticator-otlp"
        appender.context = logback
        appender.setOpenTelemetry(openTelemetry)
        appender.start()
        root.addAppender(appender)
    }

    override fun destroy() {
        root.detachAppender(appender)
        appender.stop()
    }
}
