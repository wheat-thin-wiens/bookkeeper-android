package dev.bookkeeper.android.core.network

import dev.bookkeeper.android.core.network.generated.infrastructure.Serializer
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.Error as ApiError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles book asset operations that cannot be expressed cleanly via a single generated Retrofit
 * method (specifically JSON-body `PUT /books/{id}/cover` with `cover_url`, where the OpenAPI spec
 * declares both `multipart/form-data` and `application/json`, and streaming a book file to a
 * temporary local file for previewing PDF pages).
 */
@Singleton
class BookCoverClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val assetUrlProvider: AssetUrlProvider,
) {
    suspend fun setBookCoverFromUrl(bookId: String, coverUrl: String): ApiResult<Book> =
        withContext(Dispatchers.IO) {
            val endpoint = assetUrlProvider.coverUrl(bookId)
                ?: return@withContext ApiResult.Failure("Server URL is not configured")

            val payload = buildJsonObject {
                put("cover_url", coverUrl)
            }.toString()

            val request = Request.Builder()
                .url(endpoint)
                .put(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string()
                    if (response.isSuccessful && !rawBody.isNullOrBlank()) {
                        val book = Serializer.kotlinxSerializationJson.decodeFromString<Book>(rawBody)
                        ApiResult.Success(book)
                    } else {
                        val parsedMessage = rawBody?.let {
                            runCatching {
                                Serializer.kotlinxSerializationJson.decodeFromString<ApiError>(it).error
                            }.getOrNull()
                        }
                        ApiResult.Failure(
                            message = parsedMessage ?: "HTTP ${response.code}: ${response.message}",
                            httpCode = response.code,
                        )
                    }
                }
            } catch (e: Exception) {
                ApiResult.Failure(message = e.message ?: "Failed to update cover image")
            }
        }

    suspend fun downloadFileToCache(
        bookId: String,
        fileId: String,
        targetFile: File,
    ): ApiResult<File> = withContext(Dispatchers.IO) {
        val url = assetUrlProvider.fileDownloadUrl(bookId, fileId)
            ?: return@withContext ApiResult.Failure("Server URL is not configured")

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val rawError = response.body?.string()
                    val parsedMessage = rawError?.let {
                        runCatching {
                            Serializer.kotlinxSerializationJson.decodeFromString<ApiError>(it).error
                        }.getOrNull()
                    }
                    return@withContext ApiResult.Failure(
                        message = parsedMessage ?: "Failed to load PDF (HTTP ${response.code})",
                        httpCode = response.code,
                    )
                }

                val body = response.body
                    ?: return@withContext ApiResult.Failure("Empty PDF response")

                targetFile.parentFile?.mkdirs()
                val tempPart = File(targetFile.parentFile, "${targetFile.name}.tmp")
                try {
                    body.byteStream().use { input ->
                        FileOutputStream(tempPart).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!tempPart.renameTo(targetFile)) {
                        tempPart.copyTo(targetFile, overwrite = true)
                        tempPart.delete()
                    }
                    ApiResult.Success(targetFile)
                } catch (e: Exception) {
                    tempPart.delete()
                    throw e
                }
            }
        } catch (e: Exception) {
            ApiResult.Failure(message = e.message ?: "Unable to load PDF preview")
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
