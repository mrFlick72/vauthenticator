package com.vauthenticator.server.account.domain

data class Phone(private val countryPrefix: String, private val prefix: String, private val phoneNumber: String) {

    fun formattedPhone(): String = "$countryPrefix $prefix $phoneNumber".trim { it <= ' ' }

    companion object {
        fun phoneFor(phoneNumber: String): Phone? {
            val split = phoneNumber.split(" ").dropLastWhile { it.isEmpty() }
            return when (split.size) {
                3 -> Phone(split[0], split[1], split[2])
                2 -> Phone("", split[0], split[1])
                else -> null
            }
        }
    }
}
