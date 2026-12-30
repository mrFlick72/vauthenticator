package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.password.adapter.jdbc.JdbcAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcPasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.aPasswordHasher
import com.vauthenticator.identity.ticket.adapter.jdbc.JdbcTicketRepository
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Against PostgreSQL: redeeming the ticket is what lets one of two resets win. */
class ResetPasswordAtOnceTest {

    private val accountRepository = JdbcAccountRepository(jdbcClient, transactions)
    private val accountPasswords = JdbcAccountPasswords(jdbcClient)
    private val history = JdbcPasswordHistoryRepository(1, 3, Clock.systemUTC(), jdbcClient)
    private val ticketRepository = JdbcTicketRepository(jdbcClient, Clock.systemUTC())
    private val events = RecordingEventsDispatcher()

    // hashing is after the ticket is found and before it is redeemed: both resets meet there
    private val bothFoundTheTicket = CyclicBarrier(2)
    private val hasher = object : PasswordHasher by aPasswordHasher {
        override fun hash(password: String): String {
            bothFoundTheTicket.await(10, TimeUnit.SECONDS)
            return aPasswordHasher.hash(password)
        }
    }

    private val uut = ResetPassword(
        ticketRepository,
        { _, _ -> },
        hasher,
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        accountPasswords,
        history,
        events,
        Clock.systemUTC()
    )

    @BeforeEach
    fun setUp() {
        resetDb()
        accountRepository.create(anAccount(), A_PASSWORD_HASH)
        ticketRepository.store(
            Ticket(
                TicketId("A_TICKET"), EMAIL, A_CLIENT_APP_ID, Instant.now().plusSeconds(60),
                TicketPurpose.RESET_PASSWORD
            )
        )
    }

    @Test
    fun `of two resets at once with one ticket exactly one wins`() {
        val executor = Executors.newFixedThreadPool(2)
        val results = try {
            executor.invokeAll(
                listOf("first password", "second password").map { password ->
                    Callable { runCatching { uut.execute("A_TICKET", password) }.map { password } }
                }
            ).map { it.get() }
        } finally {
            executor.shutdown()
        }

        val winner = results.single { it.isSuccess }.getOrThrow()
        assertThat(results.single { it.isFailure }.exceptionOrNull()).isInstanceOf(InvalidTicketException::class.java)
        assertThat(accountPasswords.hashOf(EMAIL)).isEqualTo("hash-of-$winner")
        // the rows: load answers at most the passwords the policy looks at
        assertThat(jdbcClient.sql("SELECT password FROM PASSWORD_HISTORY").query(String::class.java).list())
            .containsExactly("hash-of-$winner")
        assertThat(events.dispatched).hasSize(1)
    }
}
