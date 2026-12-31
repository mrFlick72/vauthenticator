package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockAppliedEvent
import com.vauthenticator.identity.support.AuthorizationServerStub
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingMessagePublisher
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.events.RequestContext
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.event.EventListener
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

private const val JANE = "jane@example.com"
private const val JOHN = "john@example.com"
private const val PASSWORD = "Jane_Passw0rd!"
private const val NEW_PASSWORD = "Jane_N3w_Passw0rd!"

// the browser of the examples: the caller of these tests is 127.0.0.1
private val BROWSER = RequestContext(
    ipAddress = "203.0.113.7",
    userAgent = "Mozilla/5.0",
    sessionReference = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
)

/**
 * The internal API answers the examples of `internal-api/`, which the tests of the authorization server will read too: a
 * change here is a change of the contract between the two servers.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "password.policy.minSize=8",
        "login.failed-login-lock.threshold=2",
        "identity.cache.account.enabled=true",
        "identity.cache.account.name=identity_account_cache_internal_api_test"
    ]
)
@Import(InternalApiContractTest.RecordedEventsConfig::class, RecordingMessagePublisher::class)
@ExtendWith(OutputCaptureExtension::class)
class InternalApiContractTest {

    class RecordedEvents {
        val events = CopyOnWriteArrayList<VAuthenticatorEvent>()

        @EventListener
        fun record(event: VAuthenticatorEvent) {
            events += event
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class RecordedEventsConfig {
        @Bean
        fun recordedEvents() = RecordedEvents()
    }

    companion object {
        private val authorizationServer = AuthorizationServerStub()

        @JvmStatic
        @DynamicPropertySource
        fun servers(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
            registry.add("identity.authorization-server.jwk-set-uri") { authorizationServer.jwkSetUri }
        }

        @JvmStatic
        @AfterAll
        fun stop() = authorizationServer.stop()
    }

    @LocalServerPort
    var apiPort: Int = 0

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var accountPasswords: AccountPasswords

    @Autowired
    lateinit var passwordHasher: PasswordHasher

    @Autowired
    lateinit var ticketRepository: TicketRepository

    @Autowired
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    @Autowired
    @Qualifier("accountCacheOperation")
    lateinit var accountCache: CacheOperation<String, String>

    @Autowired
    lateinit var recorded: RecordedEvents

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.jdbcClient.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER'), ('$VAUTHENTICATOR_ADMIN')").update()
        JdbcUtils.jdbcClient.sql("INSERT INTO GROUPS (name) VALUES ('staff')").update()
        accountCache.evictAll()
        listOf(JANE, JOHN).forEach { consecutiveFailedLogins.reset(it) }
        recorded.events.clear()
    }

    private fun jane() = Account(
        accountNonExpired = true,
        accountNonLocked = true,
        credentialsNonExpired = true,
        enabled = true,
        emailVerified = true,
        username = JANE,
        email = JANE,
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        groups = setOf("staff"),
        birthDate = Date.isoDateFor("1990-05-14"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = UserLocale.localeFrom("it-IT"),
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )

    private fun store(account: Account = jane()) = accountRepository.create(account, passwordHasher.hash(PASSWORD))

    private fun storeTicket(ticket: String, purpose: TicketPurpose) =
        ticketRepository.store(Ticket(TicketId(ticket), JANE, "a-client-app", Instant.now().plusSeconds(60), purpose))

    private fun example(name: String) = Files.readString(Path.of("src/test/resources/internal-api/$name.json"))

    private fun exampleWith(name: String, vararg values: Pair<String, String>): String =
        (objectMapper.readTree(example(name)) as ObjectNode)
            .apply { values.forEach { put(it.first, it.second) } }
            .toString()

    private fun post(path: String, body: String): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort/internal/$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${authorizationServer.internalToken()}")
            .header("User-Agent", "the-authorization-server")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    )

    private fun assertAnswer(response: HttpResponse<String>, status: Int, exampleName: String) {
        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(objectMapper.readTree(response.body())).isEqualTo(objectMapper.readTree(example(exampleName)))
    }

    private fun assertNoContent(response: HttpResponse<String>) {
        assertThat(response.statusCode()).isEqualTo(204)
        assertThat(response.body()).isEmpty()
    }

    private fun assertEventsNameTheBrowser() {
        assertThat(recorded.events).isNotEmpty
        assertThat(recorded.events).allSatisfy { assertThat(it.requestContext).isEqualTo(BROWSER) }
    }

    private fun passwordIs(username: String, password: String) =
        assertThat(passwordHasher.matches(password, accountPasswords.hashOf(username)!!)).isTrue()

    @Test
    fun `a proven password answers the account`() {
        store()

        assertAnswer(post("password-check", example("password-check-request")), 200, "password-check-proven")
    }

    @Test
    fun `an unknown username and a wrong password get the same answer`() {
        store()

        val wrongPassword = post("password-check", exampleWith("password-check-request", "password" to "wrong"))
        val unknownUsername = post("password-check", exampleWith("password-check-request", "username" to JOHN))

        assertAnswer(wrongPassword, 200, "password-check-refused")
        assertThat(unknownUsername.statusCode()).isEqualTo(wrongPassword.statusCode())
        assertThat(unknownUsername.body()).isEqualTo(wrongPassword.body())
    }

    @ParameterizedTest
    @ValueSource(strings = ["locked", "disabled", "account-expired", "credentials-expired"])
    fun `an account that may not log in is refused with its reason`(state: String) {
        store(
            when (state) {
                "locked" -> jane().lock()
                "disabled" -> jane().copy(enabled = false)
                "account-expired" -> jane().copy(accountNonExpired = false)
                else -> jane().copy(credentialsNonExpired = false)
            }
        )

        assertAnswer(post("password-check", example("password-check-request")), 200, "password-check-refused-$state")
    }

    @Test
    fun `a password check needs no client app`() {
        store()
        val request = (objectMapper.readTree(example("password-check-request")) as ObjectNode)
            .apply { remove("clientAppId") }

        assertAnswer(post("password-check", request.toString()), 200, "password-check-proven")
    }

    @Test
    fun `the lock event names the browser's address, not the caller's`() {
        store()
        val wrong = exampleWith("password-check-request", "password" to "wrong")

        post("password-check", wrong)
        post("password-check", wrong)

        val event = recorded.events.filterIsInstance<FailedLoginLockAppliedEvent>().single()
        assertThat(event.requestContext).isEqualTo(BROWSER)
        assertThat(event.clientId).isEqualTo("a-client-app")
    }

    @Test
    fun `a lookup answers the account`() {
        store()

        assertAnswer(post("account-lookup", example("account-lookup-request")), 200, "account-lookup-found")
    }

    @Test
    fun `a lookup says that a password change is pending, and leaves out what the account was not given`() {
        store(
            jane().copy(
                birthDate = null,
                phone = null,
                locale = null,
                mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
            )
        )

        val response = post("account-lookup", example("account-lookup-request"))

        assertAnswer(response, 200, "account-lookup-pending-password-change")
    }

    @Test
    fun `an unknown account is a 200 with a null account`() {
        assertAnswer(post("account-lookup", example("account-lookup-request")), 200, "account-lookup-unknown")
    }

    @Test
    fun `a lookup reads the database, never the cache`() {
        store()
        accountRepository.accountFor(JANE)
        JdbcUtils.jdbcClient.sql("UPDATE ACCOUNT SET enabled = false").update()

        val response = post("account-lookup", example("account-lookup-request"))

        assertThat(objectMapper.readTree(response.body()).get("account").get("enabled").asBoolean()).isFalse()
    }

    @Test
    fun `a lookup releases no lock, not even an expired one`() {
        store(jane().lockUntil(Instant.now().minusSeconds(60)))

        post("account-lookup", example("account-lookup-request"))

        assertThat(accountRepository.accountFor(JANE)!!.accountNonLocked).isFalse()
        assertThat(recorded.events).isEmpty()
    }

    @Test
    fun `a signup creates the account`() {
        val response = post("signup", example("signup-request"))

        assertThat(response.statusCode()).isEqualTo(201)
        assertThat(response.body()).isEmpty()
        val request = objectMapper.readTree(example("signup-request"))
        fun asked(field: String) = request.get(field).asString()
        assertThat(accountRepository.accountFor(JOHN)).isEqualTo(
            Account(
                accountNonExpired = true,
                accountNonLocked = false,
                credentialsNonExpired = true,
                enabled = false,
                emailVerified = false,
                username = asked("email"),
                email = asked("email"),
                firstName = asked("firstName"),
                lastName = asked("lastName"),
                authorities = setOf("ROLE_USER"),
                groups = emptySet(),
                birthDate = Date.isoDateFor(asked("birthDate")),
                phone = Phone.phoneFor(asked("phone")),
                locale = UserLocale.localeFrom(asked("locale")),
                mandatoryAction = AccountMandatoryAction.NO_ACTION
            )
        )
        passwordIs(JOHN, asked("password"))
        assertThat(recorded.events.map { it.clientId }).contains("a-client-app")
        assertEventsNameTheBrowser()
    }

    @Test
    fun `what an account was not given is left out of it`() {
        val request = (objectMapper.readTree(example("signup-request")) as ObjectNode)
            .apply { remove(listOf("birthDate", "phone", "locale")) }

        assertThat(post("signup", request.toString()).statusCode()).isEqualTo(201)

        val account = post("account-lookup", exampleWith("account-lookup-request", "username" to JOHN)).body()
        assertThat(account).doesNotContain("birthDate", "phone", "locale")
    }

    @Test
    fun `a reset-password challenge is issued`() {
        store()

        assertNoContent(post("reset-password-challenge", example("reset-password-challenge-request")))

        assertEventsNameTheBrowser()
    }

    @Test
    fun `a reset-password challenge for an unknown email gets the same answer`() {
        assertNoContent(post("reset-password-challenge", example("reset-password-challenge-request")))

        assertThat(recorded.events).isEmpty()
    }

    @Test
    fun `a password is reset with its ticket`() {
        store()
        storeTicket("a-reset-password-ticket", TicketPurpose.RESET_PASSWORD)

        assertNoContent(post("password-reset", example("password-reset-request")))

        passwordIs(JANE, NEW_PASSWORD)
        assertEventsNameTheBrowser()
    }

    @Test
    fun `an email is verified with its ticket`() {
        store(jane().copy(enabled = false, accountNonLocked = false, emailVerified = false))
        storeTicket("an-email-verification-ticket", TicketPurpose.EMAIL_VERIFICATION)

        assertNoContent(post("email-verification", example("email-verification-request")))

        assertThat(accountRepository.accountFor(JANE)!!.emailVerified).isTrue()
    }

    @Test
    fun `a mandatory password change is completed`() {
        store(jane().copy(mandatoryAction = AccountMandatoryAction.RESET_PASSWORD))

        assertNoContent(post("mandatory-password-change", example("mandatory-password-change-request")))

        passwordIs(JANE, NEW_PASSWORD)
        assertThat(accountRepository.accountFor(JANE)!!.mandatoryAction).isEqualTo(AccountMandatoryAction.NO_ACTION)
        assertEventsNameTheBrowser()
    }

    // the internal token is no Administrator's: the account holder's own flows must not ask for one
    @Test
    fun `an administrator account goes through its own flows`() {
        store(
            jane().copy(
                authorities = setOf(VAUTHENTICATOR_ADMIN),
                enabled = false,
                accountNonLocked = false,
                mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
            )
        )
        storeTicket("an-email-verification-ticket", TicketPurpose.EMAIL_VERIFICATION)
        storeTicket("a-reset-password-ticket", TicketPurpose.RESET_PASSWORD)

        assertNoContent(post("email-verification", example("email-verification-request")))
        assertNoContent(post("password-reset", example("password-reset-request")))
        assertNoContent(
            post(
                "mandatory-password-change",
                exampleWith("mandatory-password-change-request", "newPassword" to "Jane_Th1rd_Passw0rd!")
            )
        )
    }

    @Test
    fun `a password against the policy is refused, and the link stays usable`() {
        store()
        storeTicket("a-reset-password-ticket", TicketPurpose.RESET_PASSWORD)

        val refused = listOf(
            post("signup", exampleWith("signup-request", "password" to "short")),
            post("password-reset", exampleWith("password-reset-request", "newPassword" to "short")),
            post("mandatory-password-change", exampleWith("mandatory-password-change-request", "newPassword" to "short"))
        )

        refused.forEach { assertAnswer(it, 422, "refusal-password-policy") }
        assertNoContent(post("password-reset", example("password-reset-request")))
    }

    @Test
    fun `a signup for an email that has an account is refused`() {
        store()

        val response = post("signup", exampleWith("signup-request", "email" to JANE))

        assertAnswer(response, 422, "refusal-account-exists")
    }

    @Test
    fun `an unknown ticket is refused`() {
        assertAnswer(post("password-reset", example("password-reset-request")), 422, "refusal-invalid-ticket")
        assertAnswer(post("email-verification", example("email-verification-request")), 422, "refusal-invalid-ticket")
    }

    @Test
    fun `a password change of no account is refused`() {
        val response = post("mandatory-password-change", example("mandatory-password-change-request"))

        assertAnswer(response, 422, "refusal-account-not-found")
    }

    @Test
    fun `no answer contains a password hash`() {
        store()
        val hash = accountPasswords.hashOf(JANE)!!

        val answers = listOf(
            post("password-check", example("password-check-request")),
            post("account-lookup", example("account-lookup-request"))
        )

        answers.forEach { assertThat(it.body()).contains(JANE).doesNotContain(hash, "\"password\"") }
    }

    @Test
    fun `a body that cannot be read is a bad request, and is not logged`(output: CapturedOutput) {
        val notJson = post("password-check", """{"username": "$JANE", "password": Unquoted_Secret1}""")
        val missingField = post("password-check", """{"username": "$JANE", "password": "Quoted_Secret2"}""")
        val wrongType = post("password-reset", """{"ticket": "a", "newPassword": "b", "context": "Secret_Context3"}""")

        listOf(notJson, missingField, wrongType).forEach {
            assertThat(it.statusCode()).isEqualTo(400)
            assertThat(it.body()).doesNotContain("Secret")
        }
        assertThat(output.all).doesNotContain("Unquoted_Secret1", "Quoted_Secret2", "Secret_Context3")
        // one fixed line for each, which says which endpoint and nothing of the request
        assertThat(output.all.lines().filter { "could not be read" in it })
            .hasSize(3)
            .allMatch { "WARN" in it }
            .satisfiesExactly(
                { assertThat(it).endsWith("a request to /internal/password-check could not be read") },
                { assertThat(it).endsWith("a request to /internal/password-check could not be read") },
                { assertThat(it).endsWith("a request to /internal/password-reset could not be read") }
            )
    }
}
