package com.vauthenticator.identity.role.adapter.jdbc

import com.vauthenticator.identity.role.adapter.AbstractRoleRepositoryTest
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.JdbcUtils.initRoleTestsInDB
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.protectedRoleNames

class JdbcRoleRepositoryTest : AbstractRoleRepositoryTest() {
    override fun initRoleRepository(): RoleRepository =
        JdbcRoleRepository(jdbcClient, protectedRoleNames)

    override fun resetDatabase() {
        resetDb()
        initRoleTestsInDB()
    }

}
