package com.vauthenticator.identity.password

import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.support.BeanDefinitionOverrideException
import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.Clock
import java.util.function.Supplier

// written by the authorization server's encoders, BCryptPasswordEncoder(12) and Argon2 with the 5.8 defaults
private const val A_PASSWORD = "A_Passw0rd!"
private const val A_BCRYPT_HASH = "\$2a\$12\$x5Cj0yPX.5uzWLTLs7/u3en2EjBL1SxAKnSUvnUOqPL.4iuTjr.fO"
private const val AN_ARGON2_HASH =
    "\$argon2id\$v=19\$m=16384,t=2,p=1\$fKiMp28aUOKW5gAHRVXYhA\$zFqgC2l/pFBrnMmpIv9bWWxok46lC7fzpLMa/COdgXw"

private val ARGON2 = arrayOf(
    "password-encoder.implementation.bcrypt=false",
    "password-encoder.implementation.argon2=true"
)

/** The password wiring, with the defaults of `application.yml`. */
class PasswordConfigTest {

    private val contextRunner = ApplicationContextRunner()
        .withInitializer(ConfigDataApplicationContextInitializer())
        .withInitializer { it.beanFactory.conversionService = ApplicationConversionService.getSharedInstance() }
        .withBean(JdbcClient::class.java, Supplier { JdbcUtils.jdbcClient })
        .withBean(Clock::class.java, Supplier { Clock.systemUTC() })
        .withUserConfiguration(PasswordConfig::class.java)

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
    }

    private fun withTheHasher(vararg properties: String, check: (PasswordHasher) -> Unit) {
        contextRunner.withPropertyValues(*properties).run { check(it.getBean(PasswordHasher::class.java)) }
    }

    @Test
    fun `a hash written by the authorization server's encoder matches`() {
        withTheHasher { hasher ->
            assertThat(hasher.matches(A_PASSWORD, A_BCRYPT_HASH)).isTrue()
            assertThat(hasher.matches("another password", A_BCRYPT_HASH)).isFalse()
        }
        withTheHasher(*ARGON2) { hasher ->
            assertThat(hasher.matches(A_PASSWORD, AN_ARGON2_HASH)).isTrue()
            assertThat(hasher.matches("another password", AN_ARGON2_HASH)).isFalse()
        }
    }

    // a match reads the parameters from the hash: only a new hash shows the ones in use
    @Test
    fun `new hashes have the authorization server's parameters`() {
        withTheHasher { assertThat(it.hash(A_PASSWORD)).startsWith("\$2a\$12\$") }
        withTheHasher(*ARGON2) { assertThat(it.hash(A_PASSWORD)).startsWith("\$argon2id\$v=19\$m=16384,t=2,p=1\$") }
    }

    // as the authorization server reads it: the hashes it wrote with this value are bcrypt ones
    @Test
    fun `argon2 is not chosen by the value of the property`() {
        withTheHasher("password-encoder.implementation=argon2") {
            assertThat(it.hash(A_PASSWORD)).startsWith("\$2a\$12\$")
        }
    }

    @Test
    fun `argon2 next to bcrypt stops the start`() {
        contextRunner.withPropertyValues("password-encoder.implementation.argon2=true")
            .run {
                assertThat(it.startupFailure)
                    .isInstanceOf(BeanDefinitionOverrideException::class.java)
                    .hasMessageContaining("Invalid bean definition with name 'passwordHasher'")
            }
    }

    @Test
    fun `by default the policy asks for one special character and refuses a password of the history`() {
        contextRunner.run { context ->
            val policy = context.getBean(PasswordPolicy::class.java)
            JdbcUtils.jdbcClient.sql("INSERT INTO PASSWORD_HISTORY (user_name, password) VALUES ('a_user', :hash)")
                .param("hash", A_BCRYPT_HASH)
                .update()

            policy.accept("another_user", A_PASSWORD)
            assertThrows(PasswordPolicyViolation::class.java) { policy.accept("another_user", "APassword") }
            assertThrows(PasswordPolicyViolation::class.java) { policy.accept("a_user", A_PASSWORD) }
        }
    }

    @Test
    fun `the policy takes its values from the configuration`() {
        contextRunner
            .withPropertyValues(
                "password.policy.min-size=20",
                "password.policy.min-special-symbol=0",
                "password.policy.enable-password-reuse-prevention=false"
            )
            .run { context ->
                val policy = context.getBean(PasswordPolicy::class.java)

                assertThrows(PasswordPolicyViolation::class.java) { policy.accept("a_user", "A".repeat(19)) }
                policy.accept("a_user", "A".repeat(20))
            }
    }
}
