package com.vauthenticator.server.mfa.domain

interface EmailAssociationRepository {

    /**
     * Runs [association] the first time it is asked for this account and email, and never again, as one step: when
     * [association] fails nothing is recorded, and a caller that comes meanwhile waits for its outcome.
     */
    fun once(userName: String, email: String, association: () -> Unit)
}
