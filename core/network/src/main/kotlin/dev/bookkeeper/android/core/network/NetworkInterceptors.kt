package dev.bookkeeper.android.core.network

import dev.bookkeeper.android.core.storage.ServerConfigStore
import dev.bookkeeper.android.core.storage.TokenStore
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rewrites placeholder Retrofit URLs (https://bookkeeper.invalid/api/v1/...)
 * to the user-configured Bookkeeper server URL at request time.
 */
@Singleton
class DynamicBaseUrlInterceptor @Inject constructor(
    private val serverConfigStore: ServerConfigStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.url.host != PLACEHOLDER_HOST) {
            return chain.proceed(original)
        }

        val configuredRaw = runBlocking { serverConfigStore.getServerUrl() }
        val baseUrl = configuredRaw.toHttpUrlOrNull()
            ?: throw IOException("Bookkeeper server URL is not configured")

        val basePathSegments = baseUrl.encodedPathSegments.filter { it.isNotEmpty() }
        val requestPathSegments = original.url.encodedPathSegments.filter { it.isNotEmpty() }

        val newUrlBuilder = original.url.newBuilder()
            .scheme(baseUrl.scheme)
            .host(baseUrl.host)
            .port(baseUrl.port)
            .encodedPath("/")

        for (segment in basePathSegments) {
            newUrlBuilder.addEncodedPathSegment(segment)
        }
        for (segment in requestPathSegments) {
            newUrlBuilder.addEncodedPathSegment(segment)
        }

        val updated = original.newBuilder()
            .url(newUrlBuilder.build())
            .build()
        return chain.proceed(updated)
    }

    companion object {
        const val PLACEHOLDER_HOST = "bookkeeper.invalid"
        const val PLACEHOLDER_BASE_URL = "https://$PLACEHOLDER_HOST/api/v1/"
    }
}

/**
 * Attaches Authorization: Bearer <token> from Keystore-backed TokenStore.
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenStore: TokenStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Authorization") != null) {
            return chain.proceed(request)
        }
        val token = tokenStore.getTokenBlocking() ?: runBlocking { tokenStore.loadToken() }
        if (token.isNullOrBlank()) {
            return chain.proceed(request)
        }
        val authenticated = request.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
        return chain.proceed(authenticated)
    }
}

/**
 * Ephemeral in-memory CookieJar used strictly during the login/setup -> createAPIToken
 * handshake so the server's bookkeeper_session cookie authorizes token provisioning.
 */
@Singleton
class EphemeralCookieJar @Inject constructor() : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val list = store.getOrPut(url.host) { mutableListOf() }
        synchronized(list) {
            for (cookie in cookies) {
                list.removeAll { it.name == cookie.name }
                if (cookie.value.isNotEmpty()) {
                    list.add(cookie)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val list = store[url.host] ?: return emptyList()
        val now = System.currentTimeMillis()
        synchronized(list) {
            list.removeAll { it.expiresAt < now }
            return list.toList()
        }
    }

    fun clear() {
        store.clear()
    }
}
