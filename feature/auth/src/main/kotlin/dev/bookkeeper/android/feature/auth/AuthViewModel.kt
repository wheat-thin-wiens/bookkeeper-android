package dev.bookkeeper.android.feature.auth

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.EphemeralCookieJar
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.CreateAPITokenRequest
import dev.bookkeeper.android.core.network.generated.models.CredentialsRequest
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.BookFileStore
import dev.bookkeeper.android.core.storage.PdfLayoutMode
import dev.bookkeeper.android.core.storage.ReaderPreferences
import dev.bookkeeper.android.core.storage.ServerConfigStore
import dev.bookkeeper.android.core.storage.SessionMetadata
import dev.bookkeeper.android.core.storage.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class LoginUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val serverVerified: Boolean = false,
    val needsSetup: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class SettingsUiState(
    val session: SessionMetadata = SessionMetadata(),
    val readerPreferences: ReaderPreferences = ReaderPreferences(),
    val downloadedBytes: Long = 0L,
    val statusMessage: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val api: DefaultApi,
    private val serverConfigStore: ServerConfigStore,
    private val tokenStore: TokenStore,
    private val cookieJar: EphemeralCookieJar,
    private val bookFileStore: BookFileStore,
) : ViewModel() {

    val isAuthenticated: StateFlow<Boolean?> = combine(
        serverConfigStore.sessionMetadata,
        tokenStore.hasToken,
    ) { session, hasToken ->
        session.isConfigured && hasToken
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _downloadedBytes = MutableStateFlow(0L)
    private val _statusMessage = MutableStateFlow<String?>(null)

    val settingsState: StateFlow<SettingsUiState> = combine(
        serverConfigStore.sessionMetadata,
        serverConfigStore.readerPreferences,
        _downloadedBytes,
        _statusMessage,
    ) { session, prefs, bytes, msg ->
        SettingsUiState(
            session = session,
            readerPreferences = prefs,
            downloadedBytes = bytes,
            statusMessage = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        viewModelScope.launch {
            val savedUrl = serverConfigStore.getServerUrl()
            if (savedUrl.isNotBlank()) {
                _loginState.update { it.copy(serverUrl = savedUrl) }
            }
            refreshStorageStats()
        }
    }

    fun onServerUrlChange(value: String) {
        _loginState.update { it.copy(serverUrl = value, serverVerified = false, error = null) }
    }

    fun onUsernameChange(value: String) {
        _loginState.update { it.copy(username = value, error = null) }
    }

    fun onPasswordChange(value: String) {
        _loginState.update { it.copy(password = value, error = null) }
    }

    fun onLocalNetworkPermissionDenied() {
        _loginState.update {
            it.copy(
                error = "Local network access is required to connect to a server on your home network.",
            )
        }
    }

    fun clearLoginError() {
        _loginState.update { it.copy(error = null) }
    }

    fun checkServer() {
        val rawUrl = _loginState.value.serverUrl.trim()
        if (rawUrl.isEmpty()) {
            _loginState.update { it.copy(error = "Enter your Bookkeeper server URL") }
            return
        }
        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, error = null) }
            serverConfigStore.setServerUrl(rawUrl)
            when (val result = safeApiCall { api.getAuthStatus() }) {
                is ApiResult.Success -> {
                    _loginState.update {
                        it.copy(
                            serverUrl = ServerConfigStore.normalizeServerUrl(rawUrl),
                            serverVerified = true,
                            needsSetup = result.data.needsSetup,
                            isLoading = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            error = "Could not reach server: ${result.message}",
                        )
                    }
                }
            }
        }
    }

    fun submitCredentials() {
        val state = _loginState.value
        val rawUrl = state.serverUrl.trim()
        val username = state.username.trim()
        val password = state.password
        if (rawUrl.isEmpty() || username.isEmpty() || password.isEmpty()) {
            _loginState.update { it.copy(error = "Server URL, username, and password are required") }
            return
        }

        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, error = null) }
            serverConfigStore.setServerUrl(rawUrl)
            tokenStore.clear()
            cookieJar.clear()

            val credentials = CredentialsRequest(username = username, password = password)
            val authResult = safeApiCall {
                if (state.needsSetup) api.setupAdmin(credentials) else api.login(credentials)
            }

            when (authResult) {
                is ApiResult.Failure -> {
                    cookieJar.clear()
                    _loginState.update { it.copy(isLoading = false, error = authResult.message) }
                }
                is ApiResult.Success -> {
                    val user = authResult.data
                    val tokenName = "bookkeeper-android-${Build.MODEL}".take(60)
                    val tokenResult = safeApiCall {
                        api.createAPIToken(CreateAPITokenRequest(name = tokenName))
                    }
                    // Revoke ephemeral browser session cookie regardless of token result
                    runCatching { api.logout() }
                    cookieJar.clear()

                    when (tokenResult) {
                        is ApiResult.Failure -> {
                            _loginState.update {
                                it.copy(
                                    isLoading = false,
                                    error = "Signed in, but failed to create API token: ${tokenResult.message}",
                                )
                            }
                        }
                        is ApiResult.Success -> {
                            val created = tokenResult.data
                            tokenStore.saveToken(
                                token = created.token,
                                tokenId = created.id.toString(),
                            )
                            serverConfigStore.setUserSession(
                                username = user.username,
                                role = user.role.value,
                            )
                            _loginState.update {
                                it.copy(
                                    password = "",
                                    isLoading = false,
                                    error = null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun setPdfLayoutMode(mode: PdfLayoutMode) {
        viewModelScope.launch { serverConfigStore.setPdfLayoutMode(mode) }
    }

    fun setPdfInvertInDarkMode(invert: Boolean) {
        viewModelScope.launch { serverConfigStore.setPdfInvertInDarkMode(invert) }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { bookFileStore.totalDownloadedBytes() }
            _downloadedBytes.value = bytes
        }
    }

    fun clearDownloadedBooks() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bookFileStore.clearAll() }
            _downloadedBytes.value = 0L
            _statusMessage.value = "Cleared downloaded books"
        }
    }

    fun signOut() {
        viewModelScope.launch {
            val tokenId = tokenStore.getTokenId()
            if (tokenId != null) {
                runCatching { api.deleteAPIToken(UUID.fromString(tokenId)) }
            }
            tokenStore.clear()
            cookieJar.clear()
            serverConfigStore.clearUserSession()
        }
    }
}
