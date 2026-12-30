package com.vauthenticator.identity.account.adapter.jdbc

import com.vauthenticator.identity.account.domain.*
import com.vauthenticator.identity.account.domain.Date
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import java.sql.Timestamp

private const val UPDATE_QUERY: String = """
        UPDATE Account SET account_non_expired=:accountNonExpired,
            account_non_locked=:accountNonLocked,
            credentials_non_expired=:credentialsNonExpired,
            enabled=:enabled,
            email=:email,
            email_verified=:emailVerified,
            first_name=:firstName,
            last_name=:lastName,
            birth_date=:birthDate,
            phone=:phone,
            locale=:locale,
            mandatory_action=:mandatoryAction,
            locked_until=:lockedUntil
        WHERE username=:username
    """
private const val CREATE_QUERY: String = """
        INSERT INTO Account (
            account_non_expired,
            account_non_locked,
            credentials_non_expired,
            enabled,
            username,
            password,
            email,
            email_verified,
            first_name,
            last_name,
            birth_date,
            phone,
            locale,
            mandatory_action,
            locked_until
        ) VALUES (
            :accountNonExpired,
            :accountNonLocked,
            :credentialsNonExpired,
            :enabled,
            :username,
            :password,
            :email,
            :emailVerified,
            :firstName,
            :lastName,
            :birthDate,
            :phone,
            :locale,
            :mandatoryAction,
            :lockedUntil
        )
    """

private const val FIND_ONE_QUERY: String = """
    SELECT account_non_expired,
           account_non_locked,
           credentials_non_expired,
           enabled,
           username,
           email,
           email_verified,
           first_name,
           last_name,
           birth_date,
           phone,
           locale,
           mandatory_action,
           locked_until
     FROM Account
     WHERE username=:username
    """

// holds the row until the transaction ends: a second update waits, then reads what the first wrote
private const val FIND_ONE_FOR_UPDATE_QUERY: String = "$FIND_ONE_QUERY FOR UPDATE"

private const val FIND_ACCOUNT_ROLE_QUERY: String = """
    SELECT role_name
     FROM ACCOUNT_ROLE
     WHERE account_username=:username
    """
private const val DELETE_ACCOUNT_ROLE_QUERY = "DELETE FROM ACCOUNT_ROLE WHERE account_username=:username"
private const val INSERT_ACCOUNT_ROLE_QUERY = "INSERT INTO ACCOUNT_ROLE (account_username, role_name) VALUES (:username, :roleName)"

private const val FIND_ACCOUNT_GROUP_QUERY: String = """
    SELECT group_name
     FROM ACCOUNT_GROUP
     WHERE account_username=:username
    """
private const val DELETE_ACCOUNT_GROUP_QUERY = "DELETE FROM ACCOUNT_GROUP WHERE account_username=:username"
private const val INSERT_ACCOUNT_GROUP_QUERY = "INSERT INTO ACCOUNT_GROUP (account_username, group_name) VALUES (:username, :groupName)"

private const val FIND_FIRST_USERNAMES_MATCHING_QUERY = """
    SELECT username FROM ACCOUNT WHERE username ILIKE :pattern ESCAPE '\'
    ORDER BY username COLLATE "C" LIMIT :size
    """
private const val FIND_USERNAMES_MATCHING_AFTER_QUERY = """
    SELECT username FROM ACCOUNT WHERE username ILIKE :pattern ESCAPE '\' AND username COLLATE "C" > :after
    ORDER BY username COLLATE "C" LIMIT :size
    """

// transactions go through TransactionOperations, not @Transactional
class JdbcAccountRepository(
    private val jdbcClient: JdbcClient,
    private val transactions: TransactionOperations
) : AccountRepository {

    override fun accountFor(username: String): Account? = transactions.execute {
        readAccount(FIND_ONE_QUERY, username)
    }

    // the account row first: the roles and groups read after it include what the update waited for has written
    private fun readAccount(query: String, username: String): Account? =
        jdbcClient.sql(query)
            .param("username", username)
            .query { rs, _ ->
                Account(
                    accountNonExpired = rs.getBoolean("account_non_expired"),
                    accountNonLocked = rs.getBoolean("account_non_locked"),
                    credentialsNonExpired = rs.getBoolean("credentials_non_expired"),
                    enabled = rs.getBoolean("enabled"),
                    username = rs.getString("username"),
                    email = rs.getString("email"),
                    emailVerified = rs.getBoolean("email_verified"),
                    firstName = rs.getString("first_name"),
                    lastName = rs.getString("last_name"),
                    authorities = emptySet(),
                    birthDate = Date.isoDateFor(
                        rs.getString("birth_date").orEmpty()
                    ),
                    phone = Phone.phoneFor(rs.getString("phone").orEmpty()),
                    locale = UserLocale.localeFrom(rs.getString("locale").orEmpty()),
                    mandatoryAction = AccountMandatoryAction.valueOf(
                        rs.getString("mandatory_action")
                    ),
                    groups = emptySet(),
                    lockedUntil = rs.getTimestamp("locked_until")?.toInstant()
                )
            }
            .list()
            .firstOrNull()
            ?.copy(authorities = getUserRoleFor(username), groups = getUserGroupFor(username))

    private fun getUserRoleFor(username: String): Set<String> =
        jdbcClient.sql(FIND_ACCOUNT_ROLE_QUERY)
            .param("username", username)
            .query { rs, _ -> rs.getString("role_name") }
            .set()

    private fun getUserGroupFor(username: String): Set<String> =
        jdbcClient.sql(FIND_ACCOUNT_GROUP_QUERY)
            .param("username", username)
            .query { rs, _ -> rs.getString("group_name") }
            .set()

    override fun update(username: String, change: (Account) -> Account): Account? = transactions.execute {
        readAccount(FIND_ONE_FOR_UPDATE_QUERY, username)?.also { stored ->
            // a copy: Account is mutable, and the caller gets the account as it was
            write(username, change(stored.copy()))
        }
    }

    private fun write(username: String, account: Account) {
        if (account.username != username) {
            throw AccountUsernameChangeException("an update cannot change the username")
        }
        jdbcClient.sql(UPDATE_QUERY)
            .paramsFor(account)
            .update()
        saveRoleFor(account.username, account.authorities)
        saveGroupFor(account.username, account.groups)
    }

    override fun create(account: Account, passwordHash: String) {
        try {
            transactions.executeWithoutResult {
                jdbcClient.sql(CREATE_QUERY)
                    .paramsFor(account)
                    .param("password", passwordHash)
                    .update()
                saveRoleFor(account.username, account.authorities)
                saveGroupFor(account.username, account.groups)
            }
        } catch (e: DuplicateKeyException) {
            // no cause: an email is never in a log line
            throw AccountRegistrationException("the account already exists")
        }
    }

    override fun findUserNamesMatching(pattern: AccountPattern, after: String?, size: Int): List<String> =
        after?.let {
            jdbcClient.sql(FIND_USERNAMES_MATCHING_AFTER_QUERY)
                .param("pattern", pattern.toSqlLikePattern())
                .param("after", it)
                .param("size", size)
                .query { rs, _ -> rs.getString("username") }
                .list()
        } ?: jdbcClient.sql(FIND_FIRST_USERNAMES_MATCHING_QUERY)
            .param("pattern", pattern.toSqlLikePattern())
            .param("size", size)
            .query { rs, _ -> rs.getString("username") }
            .list()

    private fun saveRoleFor(userName: String, roles: Set<String>) {
        jdbcClient.sql(DELETE_ACCOUNT_ROLE_QUERY)
            .param("username", userName)
            .update()
        roles.forEach {
            jdbcClient.sql(INSERT_ACCOUNT_ROLE_QUERY)
                .param("username", userName)
                .param("roleName", it)
                .update()
        }
    }

    private fun saveGroupFor(userName: String, groups: Set<String>) {
        jdbcClient.sql(DELETE_ACCOUNT_GROUP_QUERY)
            .param("username", userName)
            .update()
        groups.forEach {
            jdbcClient.sql(INSERT_ACCOUNT_GROUP_QUERY)
                .param("username", userName)
                .param("groupName", it)
                .update()
        }
    }

    private fun JdbcClient.StatementSpec.paramsFor(account: Account): JdbcClient.StatementSpec =
        param("accountNonExpired", account.accountNonExpired)
            .param("accountNonLocked", account.accountNonLocked)
            .param("credentialsNonExpired", account.credentialsNonExpired)
            .param("enabled", account.enabled)
            .param("username", account.username)
            .param("email", account.email)
            .param("emailVerified", account.emailVerified)
            .param("firstName", account.firstName)
            .param("lastName", account.lastName)
            .param("birthDate", account.birthDate?.localDate)
            .param("phone", account.phone?.formattedPhone().orEmpty())
            .param("locale", account.locale?.formattedLocale().orEmpty())
            .param("mandatoryAction", account.mandatoryAction.name)
            .param("lockedUntil", account.lockedUntil?.let { Timestamp.from(it) })

}
