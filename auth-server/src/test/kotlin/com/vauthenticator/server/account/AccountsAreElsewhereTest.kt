package com.vauthenticator.server.account

import com.vauthenticator.server.account.api.AccountEndPoint
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.SecurityFixture.principalFor
import com.vauthenticator.server.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.server.web.ExceptionAdviceController
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.io.path.walk

/** Accounts, passwords, roles and groups are the identity server's (root ADR 0006): this server keeps none of them. */
class AccountsAreElsewhereTest {

    private val tablesElsewhere = listOf(
        "ACCOUNT", "ACCOUNT_ROLE", "ACCOUNT_GROUP", "ROLE", "GROUPS", "GROUPS_ROLE",
        "PASSWORD_HISTORY", "PASSWORD_LIFECYCLE_RULES"
    )

    // a table as SQL names it, with or without its schema, also after the first of a FROM list. A whole word, so
    // ACCOUNT is not found in MFA_ACCOUNT_METHODS
    private val useOfATableElsewhere = Regex(
        """\b(?:FROM(?:\s+[\w".]+(?:\s+(?:AS\s+)?\w+)?\s*,)*|JOIN|INTO|UPDATE|TABLE|EXISTS|REFERENCES|ON)\s+""" +
            """(?:"?\w+"?\.)?"?(?:${tablesElsewhere.joinToString("|")})\b""",
        RegexOption.IGNORE_CASE
    )
    private val stringLiteral = Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"")

    @Test
    fun `a table is found however SQL names it, and only as a whole word`() {
        listOf(
            "SELECT * FROM ACCOUNT", "select 1 from public.account a", "FROM \"public\".\"ROLE\"", "FROM KEYS, ACCOUNT",
            "FROM KEYS k, TICKET AS t, public.ACCOUNT_ROLE", "FROM KEYS\n   , GROUPS", "JOIN auth.GROUPS_ROLE"
        ).forEach { assertThat(useOfATableElsewhere.containsMatchIn(it)).describedAs(it).isTrue() }

        listOf(
            "SELECT * FROM MFA_ACCOUNT_METHODS", "SELECT role, account FROM KEYS", "FROM KEYS, MFA_ACCOUNT_METHODS"
        ).forEach { assertThat(useOfATableElsewhere.containsMatchIn(it)).describedAs(it).isFalse() }
    }

    @Test
    fun `no class names a table of the identity server`() {
        val sources = Path.of("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertThat(sources).isNotEmpty()

        val uses = sources.flatMap { source ->
            stringLiteral.findAll(source.readText())
                .flatMap { useOfATableElsewhere.findAll(it.value) }
                .map { "${source.fileName}: ${it.value}" }
        }

        assertThat(uses).isEmpty()
    }

    @Test
    fun `the schema has no table of the identity server`() {
        val schema = Path.of("src/main/resources/data/schema.sql").readText()
        assertThat(schema).contains("CREATE TABLE MFA_ACCOUNT_METHODS")

        assertThat(useOfATableElsewhere.findAll(schema).map { it.value }.toList()).isEmpty()
    }

    @Test
    fun `a signup with an access token and no client app in the session is forbidden`() {
        val accountFlows = mockk<AccountFlows>(relaxed = true)
        val accounts = standaloneSetup(accountEndPointWith(accountFlows))
            .setControllerAdvice(ExceptionAdviceController())
            .build()

        accounts.perform(
            post("/api/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN), listOf(Scope.SIGN_UP.content)))
                .content("""{"email":"$EMAIL","password":"secret!","firstName":"A","lastName":"B"}""")
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { accountFlows.signUp(any(), any()) }
    }

    private fun accountEndPointWith(accountFlows: AccountFlows) =
        AccountEndPoint(PermissionValidator(mockk<ClientApplicationRepository>()), accountFlows)
}
