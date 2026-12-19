package com.vauthenticator.server.management.cleanup

import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Transactional
class DatabaseTtlEntryCleanJob(
    private val jdbcClient: JdbcClient,
    private val clock: Clock
) {

    private val logger = LoggerFactory.getLogger(DatabaseTtlEntryCleanJob::class.java)

    fun execute() {
        logger.info("Job Running")
        val now = clock.instant().epochSecond

        deleteOldTicket(now)
        deleteOldKeys(now)
        logger.info("Job Completed")

    }

    private fun deleteOldKeys(now: Long) {
        val keysToBeDeleted =
            jdbcClient.sql("SELECT key_id,key_purpose  FROM KEYS WHERE key_expiration_date_timestamp < :now")
                .param("now", now)
                .query { rs, _ -> rs.getString("key_id") to rs.getString("key_purpose") }
                .list()
        keysToBeDeleted.forEach { (keyId, keyPurpose) ->
            jdbcClient.sql("DELETE FROM KEYS WHERE  key_id = :keyId AND key_purpose = :keyPurpose;")
                .param("keyId", keyId)
                .param("keyPurpose", keyPurpose)
                .update()
        }
    }

    private fun deleteOldTicket(now: Long) {
        val ticketToBeDeleted =
            jdbcClient.sql("SELECT ticket FROM TICKET WHERE ttl < :now")
                .param("now", now)
                .query(String::class.java)
                .list()
        ticketToBeDeleted.forEach {
            jdbcClient.sql("DELETE FROM TICKET WHERE ticket = :ticket")
                .param("ticket", it)
                .update()
        }
    }

}
