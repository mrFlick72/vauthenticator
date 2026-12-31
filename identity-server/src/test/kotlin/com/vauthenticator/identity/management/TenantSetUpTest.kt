package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingMessagePublisher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private const val ADMIN_EMAIL = "admin@email.com"
private const val ADMIN_PASSWORD = "secret!"

/** The Tenant Setup and the clean-up on the whole server, with no caller: the actuator has no authentication. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.endpoints.web.exposure.include=health,tenant-setup,database-clean-up"
    ]
)
@Import(RecordingMessagePublisher::class)
class TenantSetUpTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun database(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
        }
    }

    @LocalServerPort
    var apiPort: Int = 0

    @LocalManagementPort
    var managementPort: Int = 0

    @Autowired
    lateinit var context: ApplicationContext

    @Autowired
    lateinit var tenantSetUpEndPoint: TenantSetUpEndPoint

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var accountPasswords: AccountPasswords

    @Autowired
    lateinit var passwordHasher: PasswordHasher

    @Autowired
    lateinit var passwordHistoryRepository: PasswordHistoryRepository

    @Autowired
    lateinit var roleRepository: RoleRepository

    @Autowired
    lateinit var accountAdministration: AccountAdministration

    @Autowired
    lateinit var signUp: SignUp

    @Autowired
    lateinit var publisher: RecordingMessagePublisher

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        publisher.clear()
        SecurityContextHolder.clearContext()
    }

    private fun post(port: Int, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path"))
            .POST(HttpRequest.BodyPublishers.noBody())
            .build(),
        HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    private fun count(table: String) =
        JdbcUtils.jdbcClient.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    @Test
    fun `creates the default roles and an administrator with a verified email`() {
        assertThat(post(managementPort, "/actuator/tenant-setup")).isEqualTo(204)

        assertThat(roleRepository.findAll()).containsExactlyInAnyOrder(
            Role("ROLE_USER", "Generic user role"),
            Role("VAUTHENTICATOR_ADMIN", "VAuthenticator admin role")
        )
        val account = accountRepository.accountFor(ADMIN_EMAIL)!!
        assertThat(account.enabled && account.accountNonLocked && account.emailVerified).isTrue()
        assertThat(account.authorities).containsExactlyInAnyOrder("ROLE_USER", "VAUTHENTICATOR_ADMIN")
        assertThat(passwordHasher.matches(ADMIN_PASSWORD, accountPasswords.hashOf(ADMIN_EMAIL)!!)).isTrue()
        assertThat(count("PASSWORD_HISTORY")).isEqualTo(1)

        // the welcome email goes out; the email is verified, so no verification challenge follows
        assertThat(publisher.publishedTypes()).containsExactly("AccountSignedUp")
        assertThat(JsonMapper.shared().readTree(publisher.published.single()).get("clientId").asString())
            .isEqualTo("admin")
        assertThat(count("TICKET")).isZero()
    }

    @Test
    fun `the setup alone may create an administrator`() {
        val administrator = Account(
            username = EMAIL, email = EMAIL, firstName = "", lastName = "",
            authorities = setOf("VAUTHENTICATOR_ADMIN"), groups = emptySet(),
            birthDate = null, phone = null, locale = null,
            mandatoryAction = AccountMandatoryAction.NO_ACTION
        )

        assertThrows(AdministrationRequiredException::class.java) { accountAdministration.checkCreate(administrator) }
        assertThat(context.getBeansOfType(Administration::class.java).values)
            .hasOnlyElementsOfType(SecurityContextAdministration::class.java)
        assertThat(context.getBeansOfType(AccountAdministration::class.java)).hasSize(1)

        tenantSetUpEndPoint.tenantInit()
        signUp.execute(A_CLIENT_APP_ID, NewAccount(EMAIL, "A_Passw0rd!", "", "", null, null, null))

        assertThat(accountRepository.accountFor(EMAIL)!!.authorities).containsExactly("ROLE_USER")
    }

    // as on the authorization server: the setup is for a new tenant only
    @Test
    fun `a second setup is refused as a reused password and changes no account`() {
        tenantSetUpEndPoint.tenantInit()
        val account = accountRepository.accountFor(ADMIN_EMAIL)
        val hash = accountPasswords.hashOf(ADMIN_EMAIL)

        assertThrows(PasswordPolicyViolation::class.java) { tenantSetUpEndPoint.tenantInit() }
        assertThat(post(managementPort, "/actuator/tenant-setup")).isEqualTo(500)

        assertThat(accountRepository.accountFor(ADMIN_EMAIL)).isEqualTo(account)
        assertThat(accountPasswords.hashOf(ADMIN_EMAIL)).isEqualTo(hash)
        assertThat(publisher.publishedTypes()).containsExactly("AccountSignedUp")
    }

    @Test
    fun `a second setup after a password change is refused as an existing account and saves the roles again`() {
        tenantSetUpEndPoint.tenantInit()
        val newHash = passwordHasher.hash("An0ther_Password!")
        accountPasswords.change(ADMIN_EMAIL, newHash)
        passwordHistoryRepository.store(ADMIN_EMAIL, Password(newHash))
        roleRepository.save(Role("ROLE_USER", "changed by an admin"))

        assertThrows(AccountRegistrationException::class.java) { tenantSetUpEndPoint.tenantInit() }

        assertThat(accountPasswords.hashOf(ADMIN_EMAIL)).isEqualTo(newHash)
        assertThat(roleRepository.findAll()).contains(Role("ROLE_USER", "Generic user role"))
        assertThat(publisher.publishedTypes()).containsExactly("AccountSignedUp")
    }

    @Test
    fun `the clean-up deletes the expired tickets only`() {
        JdbcUtils.jdbcClient.sql(
            """
            INSERT INTO TICKET (ticket, ttl, user_name, client_application_id, purpose) VALUES
                ('AN_EXPIRED_TICKET', 1, 'a user', '', 'RESET_PASSWORD'),
                ('A_VALID_TICKET', 9999999999, 'a user', '', 'RESET_PASSWORD')
            """
        ).update()

        assertThat(post(managementPort, "/actuator/database-clean-up")).isEqualTo(204)

        assertThat(JdbcUtils.jdbcClient.sql("SELECT ticket FROM TICKET").query(String::class.java).list())
            .containsExactly("A_VALID_TICKET")
    }

    @Test
    fun `neither endpoint is served on the API port`() {
        JdbcUtils.jdbcClient.sql(
            "INSERT INTO TICKET (ticket, ttl, user_name, client_application_id, purpose) " +
                "VALUES ('AN_EXPIRED_TICKET', 1, 'a user', '', 'RESET_PASSWORD')"
        ).update()

        assertThat(managementPort).isNotEqualTo(apiPort)
        assertThat(post(apiPort, "/actuator/tenant-setup")).isEqualTo(404)
        assertThat(post(apiPort, "/actuator/database-clean-up")).isEqualTo(404)

        assertThat(count("ROLE")).isZero()
        assertThat(count("ACCOUNT")).isZero()
        assertThat(count("TICKET")).isEqualTo(1)
    }
}
