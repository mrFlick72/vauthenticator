package com.vauthenticator.identity.upgrade

import com.vauthenticator.identity.support.JdbcUtils.PASSWORD
import com.vauthenticator.identity.support.JdbcUtils.USER
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

private const val SOURCE = "identity_upgrade_source"
private const val TARGET = "identity_upgrade_target"
private const val ORDINARY_USER = "identity_upgrade_user"
private const val SOURCE_URL = "postgresql://$USER@localhost:5432/$SOURCE"
private const val TARGET_URL = "postgresql://$USER@localhost:5432/$TARGET"

private val COPIED = listOf("role", "groups", "groups_role", "account", "account_role", "account_group",
    "password_history", "password_lifecycle_rules")

/** Runs the scripts of the 0.11 upgrade on a 0.10 database, with psql and pg_dump of this machine or of a container. */
class CopyAccountsUpgradeTest {

    private val source = clientOf(SOURCE)
    private val target = clientOf(TARGET)

    @BeforeEach
    fun setUp() {
        dropDatabases()
        listOf(SOURCE, TARGET).forEach { server.sql("CREATE DATABASE $it").update() }
        source.run("src/test/resources/upgrade/authorization-server-0.10.sql")
        source.run("src/test/resources/upgrade/accounts-0.10.sql")
    }

    @Test
    fun `an empty database gets the schema and every row as it was`() {
        val before = source.rows()

        val copy = copyAccounts()

        assertThat(copy.exitCode).describedAs(copy.output).isZero()
        assertThat(target.rows()).isEqualTo(before)
        assertThat(source.rows()).isEqualTo(before)
        assertThat(target.count("ticket")).isZero()
        assertThat(copy.output).containsPattern("account_role +4").containsPattern("groups_role +0")
            .doesNotContain("{hash}", "@domain.com")
    }

    @Test
    fun `a database with the schema and no row is accepted`() {
        target.run("src/main/resources/data/schema.sql")

        val copy = copyAccounts()

        assertThat(copy.exitCode).describedAs(copy.output).isZero()
        assertThat(target.rows()).isEqualTo(source.rows())
    }

    @Test
    fun `a second run is refused`() {
        copyAccounts()

        assertRefused(copyAccounts(), "already has rows")
    }

    @Test
    fun `a database with one role is refused`() {
        target.run("src/main/resources/data/schema.sql")
        target.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER')").update()

        assertRefused(copyAccounts(), "already has rows in: role")
    }

    @Test
    fun `a database with a part of the schema is refused`() {
        target.run("src/main/resources/data/schema.sql")
        target.sql("DROP TABLE PASSWORD_HISTORY").update()
        assertRefused(copyAccounts(), "missing: password_history.password character varying(255) not null")

        target.sql("DROP TABLE ACCOUNT_ROLE, ACCOUNT_GROUP, GROUPS_ROLE, GROUPS, ROLE, ACCOUNT, TICKET, PASSWORD_LIFECYCLE_RULES").update()
        target.run("src/main/resources/data/schema.sql")
        target.sql("ALTER TABLE ACCOUNT_ROLE DROP CONSTRAINT account_role_role_name_fkey").update()
        assertRefused(copyAccounts(), "missing: account_role FOREIGN KEY (role_name) REFERENCES role(name) ON DELETE CASCADE")
    }

    @Test
    fun `a database of something else is refused`() {
        target.sql("CREATE TABLE something_else (id int)").update()

        assertRefused(copyAccounts(), "none is the identity server's")
    }

    @Test
    fun `the same database is refused, however its address is written`() {
        assertRefused(
            copyAccounts(SOURCE_URL, "postgres://$USER@127.0.0.1/$SOURCE?application_name=other"),
            "the same database"
        )
    }

    @Test
    fun `a source that is not a 0_10 database, or has no accounts, is refused`() {
        source.sql("DELETE FROM ACCOUNT").update()
        assertRefused(copyAccounts(), "no accounts")

        source.sql("ALTER TABLE ACCOUNT DROP COLUMN locked_until").update()
        assertRefused(copyAccounts(), "account.locked_until")
    }

    @Test
    fun `a source without one of its foreign keys is told so`() {
        source.sql("ALTER TABLE ACCOUNT_ROLE DROP CONSTRAINT account_role_role_name_fkey").update()

        assertThat(copyAccounts().output)
            .contains("target: account_role FOREIGN KEY (role_name) REFERENCES role(name) ON DELETE CASCADE")
    }

    @Test
    fun `a source with its tables in another schema is told what to do`() {
        source.sql("ALTER SCHEMA public RENAME TO auth; CREATE SCHEMA public").update()

        val copy = copyAccounts()
        assertRefused(copy, "in the schema auth")
        assertThat(copy.output).doesNotContain("account_non_expired")
    }

    @Test
    fun `a server that may log the statements is refused when the user cannot turn it off`() {
        server.sql("CREATE ROLE $ORDINARY_USER LOGIN PASSWORD '$PASSWORD'").update()
        server.sql("ALTER DATABASE $TARGET OWNER TO $ORDINARY_USER").update()
        val ordinaryTarget = TARGET_URL.replace("//$USER@", "//$ORDINARY_USER@")

        listOf("log_statement = 'mod'", "log_min_duration_statement = 1000", "log_min_duration_sample = 1000",
            "log_transaction_sample_rate = 0.5").forEach {
            server.sql("ALTER DATABASE $TARGET SET $it").update()
            assertRefused(copyAccounts(target = ordinaryTarget), "  ${it.replace("'", "")}")
            server.sql("ALTER DATABASE $TARGET RESET ALL").update()
        }
        val copy = copyAccounts(target = ordinaryTarget)
        assertThat(copy.exitCode).describedAs(copy.output).isZero()
    }

    @Test
    fun `a server that may log the plans of the statements is refused when the user cannot turn it off`() {
        server.sql("CREATE ROLE $ORDINARY_USER LOGIN PASSWORD '$PASSWORD'").update()
        server.sql("ALTER DATABASE $TARGET OWNER TO $ORDINARY_USER").update()
        server.sql("ALTER DATABASE $TARGET SET session_preload_libraries = 'auto_explain'").update()
        server.sql("ALTER DATABASE $TARGET SET auto_explain.log_min_duration = 1000").update()
        val ordinaryTarget = TARGET_URL.replace("//$USER@", "//$ORDINARY_USER@")

        assertRefused(copyAccounts(target = ordinaryTarget), "  auto_explain.log_min_duration = 1000")

        server.sql("ALTER ROLE $ORDINARY_USER SET auto_explain.log_min_duration = -1").update()
        val turnedOff = copyAccounts(target = ordinaryTarget)
        assertThat(turnedOff.exitCode).describedAs(turnedOff.output).isZero()
    }

    @Test
    fun `a superuser turns the log of the plans off for the copy`() {
        server.sql("ALTER DATABASE $TARGET SET session_preload_libraries = 'auto_explain'").update()
        server.sql("ALTER DATABASE $TARGET SET auto_explain.log_min_duration = 0").update()

        val copy = copyAccounts()

        assertThat(copy.exitCode).describedAs(copy.output).isZero()
    }

    @Test
    fun `a row the target cannot hold leaves it as it was, and is not shown`() {
        source.sql("ALTER TABLE ACCOUNT ALTER COLUMN first_name TYPE text").update()
        source.sql("UPDATE ACCOUNT SET first_name = repeat('x', 300) WHERE username = 'pending@domain.com'").update()

        val copy = copyAccounts()
        assertRefused(copy, "22001")
        assertThat(copy.output).contains("source: account.first_name text")
        assertThat(copy.output).contains("The target is as it was").doesNotContain("{hash}", "@domain.com", "xxx")
        assertThat(target.tables()).isEmpty()
    }

    @Test
    fun `a password is never shown`() {
        val wrong = copyAccounts("postgresql://$USER:wr%40ng-password@localhost:5432/$SOURCE", TARGET_URL)
        assertRefused(wrong, "password authentication failed")
        assertThat(wrong.output).doesNotContain("wr%40ng", "wr@ng")

        listOf(
            "jdbc:postgresql://localhost/$SOURCE?user=$USER&password=wrong",
            "postgresql://$USER@localhost/$SOURCE?password=wrong",
            "postgresql://$USER:wr@ng@localhost/$SOURCE",
            "postgresql://$USER:wr%ng@localhost/$SOURCE",
            "postgresql://$USER:wr/ng@localhost/$SOURCE",
            "postgresql://$USER:wrong",
        ).forEach {
            val refused = copyAccounts(it, TARGET_URL)
            assertThat(refused.exitCode).describedAs(it).isEqualTo(2)
            assertThat(refused.output).doesNotContain("wr@ng", "wr%ng", "wrong", "wr/ng", "ng@")
        }
    }

    @Test
    fun `a password in the address works`() {
        val copy = copyAccounts(
            "postgresql://$USER:${PASSWORD.replaceFirst("p", "%70")}@localhost:5432/$SOURCE",
            "postgresql://$USER:$PASSWORD@localhost:5432/$TARGET",
            mapOf("PGPASSWORD" to "another")
        )

        assertThat(copy.exitCode).describedAs(copy.output).isZero()
    }

    @Test
    fun `the old tables are dropped only when the MFA upgrade was done`() {
        val dropOldTables = listOf("psql", "-X", "-d", SOURCE_URL, "-f", "upgrade/0.11-drop-old-tables.sql")
        val before = source.rows()

        val tooEarly = runWithClients(dropOldTables)
        assertThat(tooEarly.exitCode).isNotZero()
        assertThat(tooEarly.output).contains("MFA_EMAIL_ASSOCIATION is missing")
        assertThat(source.rows()).isEqualTo(before)

        source.sql("CREATE TABLE MFA_EMAIL_ASSOCIATION (user_name varchar(255), email varchar(255))").update()
        val dropped = runWithClients(dropOldTables)
        assertThat(dropped.exitCode).describedAs(dropped.output).isZero()
        assertThat(source.tables()).containsExactlyInAnyOrder(
            "client_application", "keys", "mfa_account_methods", "mfa_email_association", "oauth2_authorization", "ticket"
        )
    }

    private fun assertRefused(copy: Execution, why: String) {
        assertThat(copy.exitCode).describedAs(copy.output).isEqualTo(1)
        assertThat(copy.output).contains(why)
    }

    private fun copyAccounts(
        source: String = SOURCE_URL,
        target: String = TARGET_URL,
        environment: Map<String, String> = mapOf("PGPASSWORD" to PASSWORD)
    ): Execution {
        val before = state()
        val execution = runWithClients(listOf("bash", "upgrade/0.11-copy-accounts.sh", source, target), environment)
        if (execution.exitCode != 0) {
            assertThat(state()).describedAs("a refusal changes neither database").isEqualTo(before)
        }
        return execution
    }

    private fun state() = listOf(source, target).map { database -> database.tables().associateWith { database.rowsOf(it) } }

    private fun JdbcClient.rows() = COPIED.associateWith { rowsOf(it) }

    // rows are compared as their columns in alphabetical order: the two schemas may have them in another one
    private fun JdbcClient.rowsOf(table: String) =
        sql("SELECT * FROM $table").query().listOfRows().map { it.toSortedMap().toString() }.sorted()

    private fun JdbcClient.count(table: String) =
        sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    private fun JdbcClient.tables() =
        sql("SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename")
            .query(String::class.java).list().filterNotNull()

    private fun JdbcClient.run(file: String) {
        sql(Files.readString(Paths.get(file))).update()
    }

    private class Execution(val exitCode: Int, val output: String)

    companion object {
        private val server = clientOf("postgres")

        // the same image as the PostgreSQL the tests use
        private val runner = if (listOf("psql", "pg_dump").all(::isInstalled)) emptyList() else listOf(
            "docker", "run", "--rm", "--network", "host", "-e", "PGPASSWORD",
            "-v", "${Path.of("").toAbsolutePath()}:/identity-server:ro", "-w", "/identity-server", "postgres:14-alpine"
        )

        private fun isInstalled(command: String) =
            System.getenv("PATH").split(":").any { Files.isExecutable(Path.of(it, command)) }

        private fun clientOf(database: String) =
            JdbcClient.create(DriverManagerDataSource("jdbc:postgresql://localhost:5432/$database", USER, PASSWORD))

        private fun runWithClients(
            command: List<String>,
            environment: Map<String, String> = mapOf("PGPASSWORD" to PASSWORD)
        ): Execution {
            val process = ProcessBuilder(runner + command).redirectErrorStream(true)
                .apply { environment().putAll(environment) }
                .start()
            val output = process.inputStream.bufferedReader().readText()
            return Execution(process.waitFor(), output)
        }

        @JvmStatic
        @AfterAll
        fun dropDatabases() {
            listOf(SOURCE, TARGET).forEach { server.sql("DROP DATABASE IF EXISTS $it WITH (FORCE)").update() }
            server.sql("DROP ROLE IF EXISTS $ORDINARY_USER").update()
        }
    }
}
