package com.vauthenticator.server.mfa.adapter.jdbc

import com.vauthenticator.server.mfa.domain.EmailAssociationRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations

// TransactionOperations, not @Transactional, which would commit when the association throws a checked exception
class JdbcEmailAssociationRepository(
    private val jdbcClient: JdbcClient,
    private val transactions: TransactionOperations
) : EmailAssociationRepository {

    override fun once(userName: String, email: String, association: () -> Unit) {
        transactions.executeWithoutResult {
            // the insert waits for a transaction that is inserting the same row
            val recorded = jdbcClient.sql(
                "INSERT INTO MFA_EMAIL_ASSOCIATION (user_name, email) VALUES (:userName, :email) ON CONFLICT DO NOTHING"
            )
                .param("userName", userName)
                .param("email", email)
                .update()
            if (recorded == 1) {
                association()
            }
        }
    }
}
