package com.vauthenticator.identity.password.adapter.jdbc

import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockRepository
import org.springframework.jdbc.core.simple.JdbcClient
import java.sql.Timestamp
import java.time.Instant

private const val LOCK_UNTIL_IF_UNLOCKED_QUERY = """
    UPDATE ACCOUNT SET account_non_locked = false, locked_until = :lockedUntil
     WHERE username = :username AND account_non_locked = true
    """

private const val RELEASE_IF_LOCKED_UNTIL_QUERY = """
    UPDATE ACCOUNT SET account_non_locked = true, locked_until = NULL
     WHERE username = :username AND account_non_locked = false AND locked_until = :lockedUntil
    """

class JdbcFailedLoginLockRepository(private val jdbcClient: JdbcClient) : FailedLoginLockRepository {

    override fun lockUntilIfUnlocked(userName: String, lockedUntil: Instant): Boolean =
        jdbcClient.sql(LOCK_UNTIL_IF_UNLOCKED_QUERY)
            .param("lockedUntil", Timestamp.from(lockedUntil))
            .param("username", userName)
            .update() == 1

    override fun releaseIfLockedUntil(userName: String, lockedUntil: Instant): Boolean =
        jdbcClient.sql(RELEASE_IF_LOCKED_UNTIL_QUERY)
            .param("username", userName)
            .param("lockedUntil", Timestamp.from(lockedUntil))
            .update() == 1
}
