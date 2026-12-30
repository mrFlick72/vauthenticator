package com.vauthenticator.identity.ticket.domain

import java.time.Instant

data class TicketId(val content: String) {
    // the ticket is the whole proof a link carries
    override fun toString(): String = "TicketId(*****)"
}

enum class TicketPurpose { RESET_PASSWORD, EMAIL_VERIFICATION }

data class Ticket(
    val id: TicketId,
    val userName: String,
    val clientAppId: String,
    val expiresAt: Instant,
    val purpose: TicketPurpose
)

class InvalidTicketException(message: String) : RuntimeException(message)
