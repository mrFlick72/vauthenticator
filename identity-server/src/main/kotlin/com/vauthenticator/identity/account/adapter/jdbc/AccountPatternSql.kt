package com.vauthenticator.identity.account.adapter.jdbc

import com.vauthenticator.identity.account.domain.AccountPattern

/**
 * Translates an [AccountPattern] into a SQL LIKE pattern to be used with ESCAPE '\': the LIKE wildcards `%` and `_`
 * (and the escape character itself) are escaped so they stay literal, then `*` becomes `%`.
 */
fun AccountPattern.toSqlLikePattern(): String =
    value.replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
        .replace("*", "%")
