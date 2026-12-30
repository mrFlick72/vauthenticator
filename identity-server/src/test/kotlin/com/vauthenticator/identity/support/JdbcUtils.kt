package com.vauthenticator.identity.support

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * The tests of this server have their own database, so they never share tables with the authorization server's.
 */
object JdbcUtils {
    private const val SERVER_URL = "jdbc:postgresql://localhost:5432"
    private const val DATABASE = "identity_test"

    const val URL = "$SERVER_URL/$DATABASE"
    const val USER = "postgres"
    const val PASSWORD = "postgres"

    /** CI starts from an empty PostgreSQL. The default database is only the place to ask from. */
    fun createDatabaseIfMissing() {
        val jdbcClient = JdbcClient.create(DriverManagerDataSource("$SERVER_URL/postgres", USER, PASSWORD))
        val databases = jdbcClient.sql("SELECT count(*) FROM pg_database WHERE datname = :name")
            .param("name", DATABASE)
            .query(Int::class.java)
            .single()
        if (databases == 0) {
            jdbcClient.sql("CREATE DATABASE $DATABASE").update()
        }
    }
}
