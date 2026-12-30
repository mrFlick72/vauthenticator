package com.vauthenticator.identity

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.role.adapter.AccountCacheEvictingGroupRepository
import com.vauthenticator.identity.role.adapter.AccountCacheEvictingRoleRepository
import com.vauthenticator.identity.role.domain.Group
import com.vauthenticator.identity.role.domain.GroupRepository
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.platform.cache.CacheOperation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

/**
 * A write of several statements is all or nothing, through the beans of the whole server.
 */
abstract class AbstractAtomicWritesTest {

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

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var roleRepository: RoleRepository

    @Autowired
    lateinit var groupRepository: GroupRepository

    // none with the caches off
    @Autowired(required = false)
    var caches: List<CacheOperation<String, String>> = emptyList()

    private val account = anAccount().copy(authorities = setOf("a_role"))

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        caches.forEach { it.evictAll() }
        roleRepository.save(Role("a_role", "A_ROLE"))
        roleRepository.save(Role("another_role", "ANOTHER_ROLE"))
    }

    private fun count(table: String) =
        JdbcUtils.jdbcClient.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    @Test
    fun `a failed update changes neither the account nor its roles`() {
        accountRepository.create(account, A_PASSWORD_HASH)

        assertThrows(DataIntegrityViolationException::class.java) {
            accountRepository.update(account.username) {
                it.copy(firstName = "A_NEW_FIRSTNAME", authorities = setOf("another_role", "an_unknown_role"))
            }
        }

        val firstName = JdbcUtils.jdbcClient.sql("SELECT first_name FROM ACCOUNT").query(String::class.java).single()
        val roles = JdbcUtils.jdbcClient.sql("SELECT role_name FROM ACCOUNT_ROLE").query(String::class.java).list()
        assertThat(firstName).isEqualTo(account.firstName)
        assertThat(roles).containsExactly("a_role")
    }

    @Test
    fun `a failed create writes no account`() {
        val withAnUnknownRole = account.copy(authorities = setOf("a_role", "an_unknown_role"))

        assertThrows(DataIntegrityViolationException::class.java) {
            accountRepository.create(withAnUnknownRole, A_PASSWORD_HASH)
        }

        assertThat(count("ACCOUNT")).isZero()
        assertThat(count("ACCOUNT_ROLE")).isZero()
    }

    @Test
    fun `a failed role association associates no role`() {
        groupRepository.save(Group("a_group", "A_GROUP"))

        assertThrows(DataIntegrityViolationException::class.java) {
            groupRepository.roleAssociation("a_group", "a_role", "an_unknown_role")
        }

        assertThat(count("GROUPS_ROLE")).isZero()
    }
}

// -1: no management server, these tests call beans and must not need port 8081
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1"
    ]
)
class AtomicWritesTest : AbstractAtomicWritesTest()

@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "identity.cache.account.enabled=true",
        "identity.cache.account.name=identity_account_cache_atomic_test",
        "identity.cache.role.enabled=true",
        "identity.cache.role.name=identity_role_cache_atomic_test"
    ]
)
class AtomicWritesWithCacheTest : AbstractAtomicWritesTest() {

    // or a renamed property would turn this class into the one above, and nobody would notice
    @Test
    fun `the cached repositories are in use`() {
        assertThat(caches).hasSize(2)
        assertThat(accountRepository).isInstanceOf(CachedAccountRepository::class.java)
        assertThat(roleRepository).isInstanceOf(AccountCacheEvictingRoleRepository::class.java)
        assertThat(groupRepository).isInstanceOf(AccountCacheEvictingGroupRepository::class.java)
    }
}
