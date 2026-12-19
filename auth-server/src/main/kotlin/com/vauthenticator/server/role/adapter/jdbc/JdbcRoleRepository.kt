package com.vauthenticator.server.role.adapter.jdbc

import com.vauthenticator.server.role.domain.ProtectedRoleFromDeletionException
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.role.domain.RoleRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional

private const val SAVE_QUERY: String =
    "INSERT INTO Role (name,description) VALUES (:name, :description) ON CONFLICT(name) DO UPDATE SET description=:description"
private const val FIND_ALL_QUERY: String = "SELECT name,description FROM Role"
private const val DELETE_QUERY: String = "DELETE FROM Role WHERE name=:name"

@Transactional
class JdbcRoleRepository(
    val jdbcClient: JdbcClient,
    val protectedRoleFromDeletion: List<String>
) : RoleRepository {

    @Transactional(readOnly = true)
    override fun findAll(): List<Role> =
        jdbcClient.sql(FIND_ALL_QUERY)
            .query { rs, _ -> Role(rs.getString("name"), rs.getString("description")) }
            .list()


    override fun save(role: Role) {
        jdbcClient.sql(SAVE_QUERY)
            .param("name", role.name)
            .param("description", role.description)
            .update()
    }

    override fun delete(roleName: String) {
        if (protectedRoleFromDeletion.contains(roleName)) {
            throw ProtectedRoleFromDeletionException("the role $roleName is not allowed to be deleted")
        } else {
            jdbcClient.sql(DELETE_QUERY)
                .param("name", roleName)
                .update()
        }
    }

}
