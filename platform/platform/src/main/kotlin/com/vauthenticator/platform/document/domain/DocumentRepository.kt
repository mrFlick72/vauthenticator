package com.vauthenticator.platform.document.domain

/**
 * Stores the Documents of one server. The type is the server's own Document Type name: the platform only uses it
 * to keep kinds apart, as the first segment of the storage key.
 */
interface DocumentRepository {
    /** @throws DocumentNotFoundException when no document of that type is stored at that path */
    fun loadDocument(type: String, path: String): Document

    fun saveDocument(type: String, document: Document)

    fun documentKeyFor(type: String, path: String): String {
        return "${type}/${path}"
    }
}

/** No document of the given type is stored at the given path, whatever the storage engine. */
class DocumentNotFoundException(type: String, path: String, cause: Throwable? = null) :
    RuntimeException("no $type document at $path", cause)
