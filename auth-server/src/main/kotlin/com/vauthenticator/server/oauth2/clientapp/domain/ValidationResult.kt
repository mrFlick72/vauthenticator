package com.vauthenticator.server.oauth2.clientapp.domain

typealias ValidationResults = MutableMap<String, ValidationResult>

data class ValidationResult(
    val errorMessage: String,
    val errorsCode: List<String>
)