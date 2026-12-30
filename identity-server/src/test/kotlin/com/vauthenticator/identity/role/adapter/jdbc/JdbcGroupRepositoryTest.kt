package com.vauthenticator.identity.role.adapter.jdbc

import com.vauthenticator.identity.role.adapter.AbstractGroupRepositoryTest
import com.vauthenticator.identity.role.domain.GroupRepository
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.JdbcUtils.initRoleTestsInDB
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.protectedRoleNames


class JdbcGroupRepositoryTest : AbstractGroupRepositoryTest() {

    override fun initGroupRepository(): GroupRepository =
        JdbcGroupRepository(jdbcClient, transactions)

    override fun initRoleRepository(): RoleRepository =
        JdbcRoleRepository(jdbcClient, protectedRoleNames)


    override fun resetDatabase() {
        resetDb()
        initRoleTestsInDB()

        roleRepository.save(Role("a_role_name", "a_role_description"))
        roleRepository.save(Role("another_role_name", "another_role_description"))
    }

}
