package com.vauthenticator.identity.password.adapter.jdbc

import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import org.springframework.jdbc.core.simple.JdbcClient

private const val FIND_HASH_QUERY = "SELECT password FROM ACCOUNT WHERE username=:username"
private const val CHANGE_QUERY = "UPDATE ACCOUNT SET password=:password WHERE username=:username"
private const val COMPLETE_MANDATORY_CHANGE_QUERY =
    "UPDATE ACCOUNT SET password=:password, mandatory_action='NO_ACTION' WHERE username=:username"

// one statement each, on their own columns: they never undo another change of the account
class JdbcAccountPasswords(private val jdbcClient: JdbcClient) : AccountPasswords {

    override fun hashOf(username: String): String? =
        jdbcClient.sql(FIND_HASH_QUERY)
            .param("username", username)
            .query { rs, _ -> rs.getString("password") }
            .list()
            .firstOrNull()

    override fun change(username: String, hash: String) = write(CHANGE_QUERY, username, hash)

    override fun completeMandatoryChange(username: String, hash: String) =
        write(COMPLETE_MANDATORY_CHANGE_QUERY, username, hash)

    private fun write(query: String, username: String, hash: String) {
        val written = jdbcClient.sql(query)
            .param("username", username)
            .param("password", hash)
            .update()
        if (written == 0) {
            throw UnknownAccountPasswordException("there is no account to set the password of")
        }
    }
}
