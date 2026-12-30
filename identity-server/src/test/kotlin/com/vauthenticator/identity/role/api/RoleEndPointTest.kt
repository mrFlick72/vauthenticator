package com.vauthenticator.identity.role.api

import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.role.domain.ProtectedRoleFromDeletionException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import tools.jackson.databind.ObjectMapper

private const val A_ROLE_DESCRIPTION = "A Role description"

@ExtendWith(MockKExtension::class)
internal class RoleEndPointTest {

    lateinit var mokMvc: MockMvc

    @MockK
    lateinit var roleRepository: RoleRepository

    private val objectMapper = ObjectMapper()

    @BeforeEach
    fun setUp() {
        mokMvc = standaloneSetup(RoleEndPoint(roleRepository, ApiPermissions()))
            .setControllerAdvice(ApiExceptionAdvice()).build()
    }

    @Test
    fun `find al roles`() {
        val roles = listOf(
            Role("a_role1", A_ROLE_DESCRIPTION),
            Role("a_role2", A_ROLE_DESCRIPTION),
            Role("a_role3", A_ROLE_DESCRIPTION)
        )
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:role-reader"))

        every { roleRepository.findAll() } returns roles

        mokMvc.perform(
            get("/api/roles")
                .accept(MediaType.APPLICATION_JSON)
                .principal(jwtAuthenticationToken)
        )
            .andExpect(content().string(objectMapper.writeValueAsString(roles)))

        verify { roleRepository.findAll() }
    }

    @Test
    fun `find al roles fails for insufficient scope`() {
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("mfa:enrollment"))

        mokMvc.perform(
            get("/api/roles")
                .accept(MediaType.APPLICATION_JSON)
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { roleRepository.findAll() }
    }

    @Test
    fun `save a new role`() {
        val role = Role("a_role", A_ROLE_DESCRIPTION)
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:role-writer"))
        every { roleRepository.save(role) } just runs

        mokMvc.perform(
            put("/api/roles")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(role))
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isNoContent)

        verify { roleRepository.save(role) }
    }

    @Test
    fun `save a new role fails for insufficient scope`() {
        val role = Role("a_role", A_ROLE_DESCRIPTION)
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("mfa:enrollment"))

        mokMvc.perform(
            put("/api/roles")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(role))
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { roleRepository.save(role) }
    }

    @Test
    fun `delete a new role`() {
        val role = "a_role"
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:role-eraser"))
        every { roleRepository.delete(role) } just runs

        mokMvc.perform(
            delete("/api/roles/a_role")
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isNoContent)

        verify { roleRepository.delete(role) }
    }

    @Test
    fun `delete a new role fails for insufficient scope`() {
        val role = "a_role"
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("mfa:enrollment"))

        mokMvc.perform(
            delete("/api/roles/a_role")
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { roleRepository.delete(role) }
    }

    @Test
    fun `delete a protected role fails`() {
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:role-eraser"))
        every { roleRepository.delete("ROLE_USER") } throws ProtectedRoleFromDeletionException("protected")

        mokMvc.perform(
            delete("/api/roles/ROLE_USER")
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isPreconditionFailed)
    }

    @Test
    fun `find al roles is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))

        mokMvc.perform(
            get("/api/roles")
                .accept(MediaType.APPLICATION_JSON)
                .principal(sessionUser)
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { roleRepository.findAll() }
    }

    @Test
    fun `save a new role is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        val role = Role("a_role", A_ROLE_DESCRIPTION)

        mokMvc.perform(
            put("/api/roles")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(role))
                .principal(sessionUser)
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { roleRepository.save(role) }
    }

    @Test
    fun `delete a new role is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        val role = "a_role"

        mokMvc.perform(
            delete("/api/roles/a_role")
                .principal(sessionUser)
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { roleRepository.delete(role) }
    }
}
