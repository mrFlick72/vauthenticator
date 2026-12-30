package com.vauthenticator.identity.account.domain

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock


data class AdminAccountApiRequest(
    val accountLocked: Boolean = true,
    val enabled: Boolean = true,
    var email: String = "",
    val authorities: Set<String> = setOf(),
    val mandatoryAction: AccountMandatoryAction = AccountMandatoryAction.NO_ACTION
)


class UpdateAccountAsAdmin(
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock
) {
    fun execute(
        request: AdminAccountApiRequest,
        clientAppId: String
    ) {
        val previous = accountRepository.update(request.email) { account ->
            val updated = lockStateFor(account, request.accountLocked).copy(
                enabled = request.enabled,
                authorities = request.authorities,
                mandatoryAction = request.mandatoryAction
            )
            accountAdministration.checkManage(account)
            accountAdministration.checkSave(account, updated)
            updated
        } ?: return
        // only now: the update has committed
        releasedFailedLoginLock(previous, request.accountLocked, clientAppId)
    }

    // the admin always sends the whole account: only a change of the lock state is an explicit lock or unlock
    private fun lockStateFor(account: Account, locked: Boolean) =
        when {
            locked == !account.accountNonLocked -> account
            locked -> account.lock()
            else -> account.unlock()
        }

    private fun releasedFailedLoginLock(account: Account, locked: Boolean, clientAppId: String) {
        val lockedUntil = account.lockedUntil
        if (!locked && lockedUntil != null) {
            eventsDispatcher.dispatch(
                FailedLoginLockReleasedEvent(
                    account.username,
                    clientAppId,
                    clock.instant(),
                    FailedLoginLockRelease(FailedLoginLockReleaseReason.ADMIN_UNLOCK, lockedUntil)
                )
            )
        }
    }

}
