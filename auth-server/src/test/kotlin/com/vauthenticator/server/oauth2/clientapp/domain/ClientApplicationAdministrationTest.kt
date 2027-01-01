package com.vauthenticator.server.oauth2.clientapp.domain

import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.ADMIN_FULL_ACCESS
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.INTERNAL_IDENTITY
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.KEY_EDITOR
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.SAVE_ACCOUNT
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.SAVE_CLIENT_APPLICATION
import com.vauthenticator.server.role.domain.AdministrationRequiredException
import com.vauthenticator.server.support.AdministrationFixture
import com.vauthenticator.server.support.AdministrationFixture.clientApplicationAdministrationFor
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.ClientAppFixture.aClientAppId
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ClientApplicationAdministrationTest {

    private val anAdministrator = clientApplicationAdministrationFor(AdministrationFixture.anAdministrator)
    private val notAnAdministrator = clientApplicationAdministrationFor(AdministrationFixture.notAnAdministrator)

    private val aClientApp = aClientApp(aClientAppId())
    private val anAdministratorClientApp = aClientApp(ClientAppId("admin")).copy(scopes = Scopes.from(ADMIN_FULL_ACCESS))

    @Test
    fun `a caller that is not an administrator saves a client app that is not an administrator`() {
        assertDoesNotThrow {
            notAnAdministrator.checkSave(aClientApp, aClientApp.copy(logoutUri = aClientApp.logoutUri.copy(content = "http://another_uri")))
        }
    }

    @Test
    fun `a caller that is not an administrator cannot give a client app the full access scope`() {
        assertThrows(AdministrationRequiredException::class.java) {
            notAnAdministrator.checkSave(aClientApp, aClientApp.copy(scopes = Scopes(aClientApp.scopes.content + ADMIN_FULL_ACCESS)))
        }
    }

    @Test
    fun `a caller that is not an administrator cannot change an administrator client app even keeping its scopes`() {
        assertThrows(AdministrationRequiredException::class.java) {
            notAnAdministrator.checkSave(anAdministratorClientApp, anAdministratorClientApp.copy(secret = Secret("a secret of my choice")))
        }
    }

    @Test
    fun `a caller that is not an administrator cannot take the full access scope away from a client app`() {
        assertThrows(AdministrationRequiredException::class.java) {
            notAnAdministrator.checkSave(anAdministratorClientApp, anAdministratorClientApp.copy(scopes = Scopes.from(SAVE_CLIENT_APPLICATION)))
        }
    }

    @Test
    fun `a caller that is not an administrator gives a client app granular admin scopes, also ones it does not hold`() {
        assertDoesNotThrow {
            notAnAdministrator.checkSave(aClientApp, aClientApp.copy(scopes = Scopes(aClientApp.scopes.content + SAVE_ACCOUNT + KEY_EDITOR)))
        }
    }

    @Test
    fun `a caller that is not an administrator creates a client app with granular admin scopes`() {
        assertDoesNotThrow {
            notAnAdministrator.checkSave(null, aClientApp.copy(scopes = Scopes(setOf(SAVE_CLIENT_APPLICATION, SAVE_ACCOUNT, KEY_EDITOR))))
        }
    }

    @Test
    fun `a caller that is not an administrator takes granular admin scopes away from a client app`() {
        val aClientAppWithGranularScopes = aClientApp.copy(scopes = Scopes(setOf(SAVE_ACCOUNT, KEY_EDITOR)))
        assertDoesNotThrow {
            notAnAdministrator.checkSave(aClientAppWithGranularScopes, aClientAppWithGranularScopes.copy(scopes = Scopes.from(SAVE_ACCOUNT)))
        }
    }

    @Test
    fun `a caller that is not an administrator changes the secret of a client app with granular admin scopes`() {
        val aClientAppWithGranularScopes = aClientApp.copy(scopes = Scopes(setOf(SAVE_ACCOUNT, KEY_EDITOR)))
        assertDoesNotThrow {
            notAnAdministrator.checkSave(aClientAppWithGranularScopes, aClientAppWithGranularScopes.copy(secret = Secret("a secret of my choice")))
        }
    }

    @Test
    fun `a caller that is not an administrator cannot give the full access scope together with granular admin scopes`() {
        assertThrows(AdministrationRequiredException::class.java) {
            notAnAdministrator.checkSave(aClientApp, aClientApp.copy(scopes = Scopes(setOf(SAVE_ACCOUNT, ADMIN_FULL_ACCESS))))
        }
    }

    @Test
    fun `an administrator creates a client app with the full access scope`() {
        assertDoesNotThrow { anAdministrator.checkSave(null, anAdministratorClientApp) }
    }

    @ParameterizedTest
    // the scopes of a client app are stored as one text, separated by commas, and trimmed when read, no-break spaces
    // included; a token separates them by spaces
    @ValueSource(
        strings = [
            "internal:identity", " internal:identity", "\u00a0internal:identity", "openid,internal:identity",
            "openid, internal:identity ", "openid internal:identity"
        ]
    )
    fun `nobody saves a client app with the internal scope`(scope: String) {
        val requested = aClientApp.copy(scopes = Scopes(aClientApp.scopes.content + Scope(scope)))

        listOf(anAdministrator, notAnAdministrator).forEach { caller ->
            listOf(null, aClientApp, requested).forEach { stored ->
                val refusal = assertThrows(InvalidAppDataException::class.java) { caller.checkSave(stored, requested) }
                assertEquals(setOf("client_application.scopes"), refusal.validationResults.keys)
            }
        }
    }

    @Test
    fun `a client app stored with the internal scope is saved without it, or deleted`() {
        val stored = aClientApp.copy(scopes = Scopes(aClientApp.scopes.content + INTERNAL_IDENTITY))

        assertDoesNotThrow { notAnAdministrator.checkSave(stored, aClientApp) }
        assertDoesNotThrow { notAnAdministrator.checkDelete(stored) }
    }

    @Test
    fun `a scope that only resembles the internal one is a scope like any other`() {
        val scopes = Scopes.from(Scope("internal:identity-reader"), Scope("an-internal:identity"), Scope("INTERNAL:IDENTITY"))

        assertDoesNotThrow { notAnAdministrator.checkSave(null, aClientApp.copy(scopes = scopes)) }
    }

    @Test
    fun `a caller that is not an administrator cannot delete an administrator client app`() {
        assertThrows(AdministrationRequiredException::class.java) {
            notAnAdministrator.checkDelete(anAdministratorClientApp)
        }
    }

    @Test
    fun `a caller that is not an administrator deletes a client app that is not an administrator`() {
        assertDoesNotThrow { notAnAdministrator.checkDelete(aClientApp) }
    }

    @Test
    fun `deleting a client app that does not exist does not ask whether the caller is an administrator`() {
        assertDoesNotThrow { notAnAdministrator.checkDelete(null) }
    }
}
