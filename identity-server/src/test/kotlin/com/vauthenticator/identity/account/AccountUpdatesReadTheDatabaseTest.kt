package com.vauthenticator.identity.account

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.account.api.AdminApiAccountEndPoint
import com.vauthenticator.identity.account.domain.AdminAccountApiRequest
import com.vauthenticator.identity.account.domain.SaveAccount
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.platform.cache.RedisCacheOperation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import io.mockk.Called
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration

/** Updates start from the stored row, with the cache on. */
class AccountUpdatesReadTheDatabaseTest {

    private val accountCache =
        RedisCacheOperation<String, String>("identity_account_cache_test", Duration.ofMinutes(1), aRedisTemplate())
    private val jdbcAccountRepository = JdbcAccountRepository(jdbcClient, transactions)
    private val accountRepository =
        CachedAccountRepository(AccountCacheContentConverter(ObjectMapper()), accountCache, jdbcAccountRepository)
    private val eventsDispatcher = mockk<EventsDispatcher<VAuthenticatorEvent>>()
    private val accountAdministration = accountAdministrationFor(notAnAdministrator)
    private val updateAccountAsAdmin =
        UpdateAccountAsAdmin(accountRepository, accountAdministration, eventsDispatcher, Clock.systemUTC())
    private val saveAccount = SaveAccount(accountRepository, accountAdministration)

    private val account = anAccount().copy(accountNonLocked = true)

    @BeforeEach
    fun setUp() {
        resetDb()
        accountCache.evictAll()
        jdbcClient.sql("INSERT INTO ROLE (name) VALUES (:name)").param("name", VAUTHENTICATOR_ADMIN).update()
        accountRepository.create(account, A_PASSWORD_HASH)
        accountRepository.accountFor(EMAIL)
    }

    private fun giveTheStoredAccountTheAdministratorRole() {
        jdbcClient.sql("INSERT INTO ACCOUNT_ROLE (account_username, role_name) VALUES (:username, :role)")
            .param("username", EMAIL)
            .param("role", VAUTHENTICATOR_ADMIN)
            .update()
    }

    @Test
    fun `an update checks the stored roles`() {
        giveTheStoredAccountTheAdministratorRole()

        assertThrows(AdministrationRequiredException::class.java) {
            updateAccountAsAdmin.execute(
                AdminAccountApiRequest(email = EMAIL, enabled = false, accountLocked = false),
                A_CLIENT_APP_ID
            )
        }

        assertEquals(
            account.copy(authorities = setOf(VAUTHENTICATOR_ADMIN)),
            jdbcAccountRepository.accountFor(EMAIL)
        )
    }

    @Test
    fun `a profile save changes the profile only`() {
        giveTheStoredAccountTheAdministratorRole()
        jdbcClient.sql("UPDATE ACCOUNT SET account_non_locked=false").update()

        saveAccount.execute(EMAIL, account.copy(firstName = "A_NEW_FIRSTNAME"))

        assertEquals(
            account.copy(
                firstName = "A_NEW_FIRSTNAME",
                accountNonLocked = false,
                authorities = setOf(VAUTHENTICATOR_ADMIN)
            ),
            jdbcAccountRepository.accountFor(EMAIL)
        )
    }

    @Test
    fun `an update of a missing account drops its cache entry`() {
        jdbcClient.sql("DELETE FROM ACCOUNT").update()
        val caller = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-writer"))

        standaloneSetup(AdminApiAccountEndPoint(accountRepository, updateAccountAsAdmin, ApiPermissions())).build()
            .perform(
                put("/api/admin/accounts")
                    .contentType(APPLICATION_JSON)
                    .content(ObjectMapper().writeValueAsString(AdminAccountApiRequest(email = EMAIL)))
                    .principal(caller)
            )
            .andExpect(status().isNoContent)

        verify { eventsDispatcher wasNot Called }
        assertNull(accountCache.get(EMAIL))
    }
}
