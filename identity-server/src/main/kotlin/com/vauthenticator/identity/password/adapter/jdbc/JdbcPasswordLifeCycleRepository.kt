package com.vauthenticator.identity.password.adapter.jdbc

import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRule
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.core.RowMapper
import java.time.Duration
import java.time.LocalDateTime

private const val UPSERT_RULE_QUERY = """
    INSERT INTO PASSWORD_LIFECYCLE_RULES (user_name, evaluation_interval_seconds, created_at, last_evaluation_date, action) VALUES (:userName, :interval, :creationDate, :lastEvaluationDate, :action)
    ON CONFLICT (user_name, action) DO UPDATE
    SET evaluation_interval_seconds = EXCLUDED.evaluation_interval_seconds, created_at = EXCLUDED.created_at, last_evaluation_date = EXCLUDED.last_evaluation_date
    """
private const val DELETE_RULE_QUERY = "DELETE FROM PASSWORD_LIFECYCLE_RULES WHERE user_name = :userName AND action = :action"
private const val UPDATE_LAST_EVALUATION_DATE_QUERY =
    "UPDATE PASSWORD_LIFECYCLE_RULES SET last_evaluation_date = :lastEvaluationDate WHERE user_name = :userName AND action = :action"
private const val FIND_RULES_FOR_USER_QUERY =
    "SELECT * FROM PASSWORD_LIFECYCLE_RULES WHERE user_name = :userName ORDER BY action"
private const val FIND_FIRST_RULES_QUERY =
    "SELECT * FROM PASSWORD_LIFECYCLE_RULES ORDER BY user_name, action LIMIT :size"
private const val FIND_RULES_AFTER_QUERY =
    "SELECT * FROM PASSWORD_LIFECYCLE_RULES WHERE (user_name, action) > (:afterUserName, :afterAction) ORDER BY user_name, action LIMIT :size"

class JdbcPasswordLifeCycleRepository(private val jdbcClient: JdbcClient) : PasswordLifeCycleRepository {

    private val ruleMapper = RowMapper { rs, _ ->
        PasswordLifeCycleRule(
            userName = rs.getString("user_name"),
            interval = Duration.ofSeconds(rs.getLong("evaluation_interval_seconds")),
            creationDate = rs.getObject("created_at", LocalDateTime::class.java),
            lastEvaluationDate = rs.getObject("last_evaluation_date", LocalDateTime::class.java),
            action = PasswordLifeCycleAction.valueOf(rs.getString("action"))
        )
    }

    override fun store(rule: PasswordLifeCycleRule) {
        jdbcClient.sql(UPSERT_RULE_QUERY)
            .param("userName", rule.userName)
            .param("interval", rule.interval.seconds)
            .param("creationDate", rule.creationDate)
            .param("lastEvaluationDate", rule.lastEvaluationDate)
            .param("action", rule.action.name)
            .update()
    }

    override fun delete(userName: String, action: PasswordLifeCycleAction): Int =
        jdbcClient.sql(DELETE_RULE_QUERY)
            .param("userName", userName)
            .param("action", action.name)
            .update()

    override fun updateLastEvaluationDate(rule: PasswordLifeCycleRule, lastEvaluationDate: LocalDateTime) {
        jdbcClient.sql(UPDATE_LAST_EVALUATION_DATE_QUERY)
            .param("lastEvaluationDate", lastEvaluationDate)
            .param("userName", rule.userName)
            .param("action", rule.action.name)
            .update()
    }

    override fun findRulesFor(userName: String): List<PasswordLifeCycleRule> =
        jdbcClient.sql(FIND_RULES_FOR_USER_QUERY)
            .param("userName", userName)
            .query(ruleMapper)
            .list()

    override fun findAllRulesAfter(after: PasswordLifeCycleRule?, size: Int): List<PasswordLifeCycleRule> =
        after?.let {
            jdbcClient.sql(FIND_RULES_AFTER_QUERY)
                .param("afterUserName", it.userName)
                .param("afterAction", it.action.name)
                .param("size", size)
                .query(ruleMapper)
                .list()
        } ?: jdbcClient.sql(FIND_FIRST_RULES_QUERY)
            .param("size", size)
            .query(ruleMapper)
            .list()
}
