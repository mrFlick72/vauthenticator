package com.vauthenticator.server.oauth2.clientapp.domain

class InsufficientClientApplicationScopeException(message: String) : RuntimeException(message)

class UnsupportedClientAppOperationException(message: String) : RuntimeException(message)

class InvalidAppDataException(message: String, val validationResults: ValidationResults) : RuntimeException(message) {

    companion object {
        fun exceptionFrom(content: ValidationResults): InvalidAppDataException =
            InvalidAppDataException(content.toString(), content)
    }
}
