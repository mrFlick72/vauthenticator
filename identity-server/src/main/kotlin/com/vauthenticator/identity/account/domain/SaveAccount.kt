package com.vauthenticator.identity.account.domain

/** The account holder updates their own profile. */
class SaveAccount(
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration
) {
    fun execute(userName: String, account: Account) {
        ownershipCheck(userName, account)
        accountRepository.update(userName) { stored ->
            val accountToBeSaved = stored.copy(
                firstName = account.firstName,
                lastName = account.lastName,
                birthDate = account.birthDate,
                phone = account.phone,
                locale = account.locale,
            )
            accountAdministration.checkSave(stored, accountToBeSaved)
            accountToBeSaved
        }
    }

    private fun ownershipCheck(userName: String, account: Account) {
        if (account.email.isNotEmpty() && account.email != userName) {
            throw AccountOwnershipException("the account to update does not belong to the authenticated user")
        }
    }
}
