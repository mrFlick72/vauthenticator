package com.vauthenticator.communication

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class CommunicationServerApplication

fun main(args: Array<String>) {
    runApplication<CommunicationServerApplication>(*args)
}
