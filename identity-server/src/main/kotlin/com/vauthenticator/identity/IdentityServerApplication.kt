package com.vauthenticator.identity

import com.vauthenticator.platform.document.autoconfigure.DocumentAutoConfiguration
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

// no Documents here: the platform would otherwise stop the startup for the lack of document.engine
@SpringBootApplication(exclude = [DocumentAutoConfiguration::class])
@ConfigurationPropertiesScan
class IdentityServerApplication

fun main(args: Array<String>) {
    runApplication<IdentityServerApplication>(*args)
}
