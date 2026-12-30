package com.vauthenticator.identity.support

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Files
import java.nio.file.Paths
import javax.sql.DataSource

/**
 * The tests of this server have their own database, so they never share tables with the authorization server's.
 */
object JdbcUtils {
    private const val SERVER_URL = "jdbc:postgresql://localhost:5432"
    private const val DATABASE = "identity_test"

    const val URL = "$SERVER_URL/$DATABASE"
    const val USER = "postgres"
    const val PASSWORD = "postgres"

    private val TABLES =
        listOf("ACCOUNT_ROLE", "ACCOUNT_GROUP", "GROUPS_ROLE", "ACCOUNT", "ROLE", "GROUPS", "PASSWORD_HISTORY", "TICKET",
            "PASSWORD_LIFECYCLE_RULES")

    // one DataSource, so a test transaction opened on it covers the statements of jdbcClient
    val dataSource: DataSource by lazy {
        createDatabaseIfMissing()
        DriverManagerDataSource(URL, USER, PASSWORD)
    }

    val jdbcClient: JdbcClient by lazy { JdbcClient.create(dataSource) }

    // on the DataSource of jdbcClient, so its statements run inside the transaction
    val transactions: TransactionTemplate by lazy { TransactionTemplate(DataSourceTransactionManager(dataSource)) }

    fun resetDb() {
        TABLES.forEach { jdbcClient.sql("DROP TABLE IF EXISTS $it CASCADE").update() }
        jdbcClient.sql(Files.readString(Paths.get("src/main/resources/data/schema.sql"))).update()
    }

    fun initRoleTestsInDB() {
        jdbcClient.sql("INSERT INTO ROLE (name,description) VALUES ('a_role','A_ROLE')").update()
    }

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
