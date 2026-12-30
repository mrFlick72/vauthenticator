package com.vauthenticator.identity.password.domain.failedloginlock

import java.time.Duration

interface ConsecutiveFailedLogins {
    /** @return the count, which is forgotten after [window] without another failure */
    fun increment(userName: String, window: Duration): Long

    fun reset(userName: String)
}
