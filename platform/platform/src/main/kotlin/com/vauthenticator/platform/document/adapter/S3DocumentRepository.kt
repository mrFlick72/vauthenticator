package com.vauthenticator.platform.document.adapter

import com.vauthenticator.platform.document.domain.Document
import com.vauthenticator.platform.document.domain.DocumentNotFoundException
import com.vauthenticator.platform.document.domain.DocumentRepository
import java.io.IOException
import software.amazon.awssdk.core.ResponseInputStream
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectResponse
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.PutObjectRequest


class S3DocumentRepository(private val s3Client: S3Client, private val buketName: String) :
    DocumentRepository {

    override fun loadDocument(type: String, path: String): Document {
        val request = GetObjectRequest.builder().bucket(buketName).key(documentKeyFor(type, path)).build()
        val response = try {
            s3Client.getObject(request)
        } catch (e: NoSuchKeyException) {
            throw DocumentNotFoundException(type, path, e)
        }
        return Document(
            response.response().contentType(),
            path,
            readAllBytesFrom(response)
        )
    }


    override fun saveDocument(type: String, document: Document) {
        s3Client.putObject(
            PutObjectRequest.builder()
                .bucket(buketName)
                .key(documentKeyFor(type, document.path))
                .contentType(document.contentType)
                .build(),
            RequestBody.fromBytes(document.content)
        )
    }
}

private fun readAllBytesFrom(response: ResponseInputStream<GetObjectResponse?>): ByteArray {
    return try {
        response.readAllBytes()
    } catch (e: IOException) {
        ByteArray(0)
    }
}
