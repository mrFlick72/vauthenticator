package com.vauthenticator.identity.password.adapter.jdbc

import com.vauthenticator.identity.password.adapter.AbstractPasswordHistoryRepositoryTest
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import java.time.Clock

class JdbcPasswordHistoryRepositoryTest : AbstractPasswordHistoryRepositoryTest() {
    override fun initPasswordHistoryRepository(): PasswordHistoryRepository =
        JdbcPasswordHistoryRepository(
            2,
            3,
            Clock.systemUTC(),
            jdbcClient
        )

    override fun resetDatabase() {
        resetDb()
    }

    override fun loadActualSizeFor(userName: String): List<Map<String, Any>> {
        return jdbcClient.sql("SELECT * FROM PASSWORD_HISTORY WHERE user_name = :userName")
            .param("userName", userName)
            .query { rs, _ ->
                mapOf(
                    "user_name" to rs.getString("user_name"),
                    "created_at" to rs.getLong("created_at"),
                    "password" to rs.getString("password")
                )
            }
            .list()
    }

}