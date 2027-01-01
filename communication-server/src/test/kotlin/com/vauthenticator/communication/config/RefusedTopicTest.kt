package com.vauthenticator.communication.config

import com.vauthenticator.platform.messaging.autoconfigure.MessagingAutoConfiguration
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.apache.kafka.clients.admin.Admin
import org.apache.kafka.common.acl.AccessControlEntry
import org.apache.kafka.common.acl.AclBinding
import org.apache.kafka.common.acl.AclOperation
import org.apache.kafka.common.acl.AclPermissionType
import org.apache.kafka.common.resource.PatternType
import org.apache.kafka.common.resource.ResourcePattern
import org.apache.kafka.common.resource.ResourceType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import java.util.concurrent.CopyOnWriteArrayList

private const val TOPIC = "identity-server-events"

/** With the settings of `application.yml`, on a broker that checks ACLs. */
@ExtendWith(OutputCaptureExtension::class)
class RefusedTopicTest {

    companion object {
        private val broker = EmbeddedKafkaKraftBroker(1, 1, TOPIC).apply {
            brokerProperty("authorizer.class.name", "org.apache.kafka.metadata.authorizer.StandardAuthorizer")
            brokerProperty("allow.everyone.if.no.acl.found", "true")
        }

        @BeforeAll
        @JvmStatic
        fun startBroker() = broker.afterPropertiesSet()

        @AfterAll
        @JvmStatic
        fun stopBroker() = broker.destroy()
    }

    private val readRefused = acl(AclOperation.READ, AclPermissionType.DENY)

    private fun acl(operation: AclOperation, permission: AclPermissionType) = AclBinding(
        ResourcePattern(ResourceType.TOPIC, TOPIC, PatternType.LITERAL),
        AccessControlEntry("User:ANONYMOUS", "*", operation, permission)
    )

    @Test
    fun `a topic refused at start is read once it is allowed`(output: CapturedOutput) {
        val received = CopyOnWriteArrayList<String>()

        Admin.create(mapOf("bootstrap.servers" to broker.brokersAsString)).use { admin ->
            admin.createAcls(listOf(acl(AclOperation.ALL, AclPermissionType.ALLOW), readRefused)).all().get()

            ApplicationContextRunner()
                .withInitializer(ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(MessagingAutoConfiguration::class.java, KafkaAutoConfiguration::class.java))
                .withPropertyValues("spring.kafka.bootstrap-servers=${broker.brokersAsString}")
                .withBean(MessageSubscription::class.java, { MessageSubscription(TOPIC, MessageHandler { received.add(it.payload) }) })
                .run { context ->
                    @Suppress("UNCHECKED_CAST")
                    (context.getBean(KafkaTemplate::class.java) as KafkaTemplate<String, String>).send(TOPIC, "a payload").get()
                    eventually { assertThat(output).contains("TopicAuthorizationException") }
                    assertThat(received).isEmpty()

                    admin.deleteAcls(listOf(readRefused.toFilter())).all().get()

                    eventually { assertThat(received).containsExactly("a payload") }
                }
        }
    }

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.nanoTime() + 30_000_000_000
        while (true) {
            try {
                return assertion()
            } catch (e: AssertionError) {
                if (System.nanoTime() > deadline) throw e
                Thread.sleep(100)
            }
        }
    }
}
