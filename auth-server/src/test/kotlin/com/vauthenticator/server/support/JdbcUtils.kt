package com.vauthenticator.server.support

import org.postgresql.Driver
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.SimpleDriverDataSource
import java.nio.file.Files
import java.nio.file.Paths
import javax.sql.DataSource

val logger: Logger = LoggerFactory.getLogger(JdbcUtils::class.java)

object JdbcUtils {

    // one DataSource, so a test transaction opened on it covers the statements of jdbcClient
    val dataSource: DataSource = SimpleDriverDataSource(
        Driver(),
        "jdbc:postgresql://localhost:5432/",
        "postgres",
        "postgres"
    )

    val jdbcClient: JdbcClient = JdbcClient.create(dataSource)


    fun resetDb() {
        try {
            jdbcClient.sql("DROP TABLE IF EXISTS CLIENT_APPLICATION;").update()
            jdbcClient.sql("DROP TABLE IF EXISTS KEYS;").update()
            jdbcClient.sql("DROP TABLE IF EXISTS TICKET;").update()
            jdbcClient.sql("DROP TABLE IF EXISTS MFA_ACCOUNT_METHODS;").update()
            jdbcClient.sql("DROP TABLE IF EXISTS MFA_EMAIL_ASSOCIATION;").update()
            jdbcClient.sql("DROP TABLE IF EXISTS oauth2_authorization;").update()
            jdbcClient.sql(Files.readString(Paths.get("src/main/resources/data/schema.sql"))).update()
        } catch (e: java.lang.Exception) {
            logger.error(e.message)
        }
    }
}