package dev.bookkeeper.android.core.network

import dev.bookkeeper.android.core.network.generated.infrastructure.Serializer
import dev.bookkeeper.android.core.network.generated.models.Error as ApiError
import dev.bookkeeper.android.core.storage.ServerConfigStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import retrofit2.Response
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for constructing Bookkeeper asset URLs (covers and book files)
 * so dynamic base URLs and query parameters stay consistent across Coil, WorkManager, and UI.
 */
@Singleton
class AssetUrlProvider @Inject constructor(
    private val serverConfigStore: ServerConfigStore,
) {
    val serverBaseUrl: Flow<String> = serverConfigStore.sessionMetadata.map { it.serverUrl }

    suspend fun coverUrl(bookId: String, cacheBust: String? = null): String? {
        return coverUrlForBase(serverConfigStore.getServerUrl(), bookId, cacheBust)
    }

    fun coverUrlForBase(baseUrl: String, bookId: String, cacheBust: String? = null): String? {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) return null
        val path = "$base/api/v1/books/$bookId/cover"
        val version = cacheBust?.trim()?.takeIf { it.isNotEmpty() } ?: return path
        val encoded = URLEncoder.encode(version, StandardCharsets.UTF_8.name())
        return "$path?v=$encoded"
    }

    suspend fun fileDownloadUrl(
        bookId: String,
        fileId: String,
        cleanPdf: Boolean = false,
    ): String? {
        val base = serverConfigStore.getServerUrl().trim().trimEnd('/')
        if (base.isEmpty()) return null
        val query = if (cleanPdf) "?clean=true" else ""
        return "$base/api/v1/books/$bookId/files/$fileId$query"
    }
}

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Failure(val message: String, val httpCode: Int? = null) : ApiResult<Nothing>
}

suspend inline fun <T> safeApiCall(crossinline call: suspend () -> Response<T>): ApiResult<T> {
    return try {
        val response = call()
        if (response.isSuccessful) {
            val body = response.body()
            @Suppress("UNCHECKED_CAST")
            if (body != null) {
                ApiResult.Success(body)
            } else {
                ApiResult.Success(Unit as T)
            }
        } else {
            val rawError = response.errorBody()?.string()
            val parsedMessage = rawError?.let {
                runCatching {
                    Serializer.kotlinxSerializationJson.decodeFromString<ApiError>(it).error
                }.getOrNull()
            }
            ApiResult.Failure(
                message = parsedMessage ?: "HTTP ${response.code()}: ${response.message()}",
                httpCode = response.code(),
            )
        }
    } catch (e: Exception) {
        ApiResult.Failure(message = e.message ?: "Network error")
    }
}
