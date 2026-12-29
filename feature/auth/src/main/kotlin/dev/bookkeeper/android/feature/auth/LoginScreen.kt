package dev.bookkeeper.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bookkeeper.android.core.network.isLocalNetworkUrl
import dev.bookkeeper.android.core.ui.components.ErrorBanner

private enum class PendingLoginAction {
    CHECK_SERVER,
    SUBMIT_CREDENTIALS,
}

@Composable
fun LoginScreen(
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.loginState.collectAsStateWithLifecycle()
    var showPassword by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingLoginAction?>(null) }

    val localNetworkPermission = rememberLocalNetworkPermissionState { granted ->
        val action = pendingAction
        pendingAction = null
        if (granted) {
            viewModel.clearLoginError()
            when (action) {
                PendingLoginAction.CHECK_SERVER -> viewModel.checkServer()
                PendingLoginAction.SUBMIT_CREDENTIALS -> viewModel.submitCredentials()
                null -> Unit
            }
        } else if (action != null) {
            viewModel.onLocalNetworkPermissionDenied()
        }
    }

    val isLocalUrl = remember(state.serverUrl) { isLocalNetworkUrl(state.serverUrl) }

    fun runWithLocalNetworkCheck(action: PendingLoginAction) {
        if (isLocalUrl && !localNetworkPermission.isGranted) {
            pendingAction = action
            if (localNetworkPermission.isPermanentlyDenied) {
                pendingAction = null
                viewModel.onLocalNetworkPermissionDenied()
                localNetworkPermission.openSettings()
            } else {
                localNetworkPermission.requestPermission()
            }
            return
        }
        when (action) {
            PendingLoginAction.CHECK_SERVER -> viewModel.checkServer()
            PendingLoginAction.SUBMIT_CREDENTIALS -> viewModel.submitCredentials()
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Bookkeeper",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = if (state.needsSetup) "Create your administrator account" else "Connect to your book server",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(16.dp))

                state.error?.let { err ->
                    ErrorBanner(message = err, modifier = Modifier.padding(bottom = 12.dp))
                }

                OutlinedTextField(
                    value = state.serverUrl,
                    onValueChange = viewModel::onServerUrlChange,
                    label = { Text("Server URL") },
                    placeholder = { Text("https://books.example.com") },
                    singleLine = true,
                    trailingIcon = {
                        if (state.serverVerified) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = "Connected",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { runWithLocalNetworkCheck(PendingLoginAction.CHECK_SERVER) },
                        enabled = !state.isLoading && state.serverUrl.isNotBlank(),
                    ) {
                        Text(if (state.serverVerified) "Re-check Server" else "Test Connection")
                    }
                }

                if (!localNetworkPermission.isGranted && (isLocalUrl || state.error != null)) {
                    Spacer(Modifier.height(12.dp))
                    LocalNetworkPermissionCard(
                        isLocalUrl = isLocalUrl,
                        isPermanentlyDenied = localNetworkPermission.isPermanentlyDenied,
                        onAllowClick = {
                            if (localNetworkPermission.isPermanentlyDenied) {
                                localNetworkPermission.openSettings()
                            } else {
                                localNetworkPermission.requestPermission()
                            }
                        },
                        onOpenSettingsClick = localNetworkPermission::openSettings,
                        showSettingsFallback = localNetworkPermission.hasRequested && !localNetworkPermission.isPermanentlyDenied,
                    )
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = state.username,
                    onValueChange = viewModel::onUsernameChange,
                    label = { Text("Username") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = state.password,
                    onValueChange = viewModel::onPasswordChange,
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { runWithLocalNetworkCheck(PendingLoginAction.SUBMIT_CREDENTIALS) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(24.dp))

                Button(
                    onClick = { runWithLocalNetworkCheck(PendingLoginAction.SUBMIT_CREDENTIALS) },
                    enabled = !state.isLoading &&
                        state.serverUrl.isNotBlank() &&
                        state.username.isNotBlank() &&
                        state.password.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(if (state.needsSetup) "Create Admin & Sign In" else "Sign In")
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalNetworkPermissionCard(
    isLocalUrl: Boolean,
    isPermanentlyDenied: Boolean,
    showSettingsFallback: Boolean,
    onAllowClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Router,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = if (isLocalUrl) "Local network access required" else "Connecting to a local server?",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = if (isPermanentlyDenied) {
                    "Local network permission is currently blocked. Enable Nearby devices in App Settings to reach servers on your home network."
                } else {
                    "Allow Bookkeeper to find and connect to servers on your local network."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (showSettingsFallback) {
                    TextButton(onClick = onOpenSettingsClick) {
                        Text("Settings")
                    }
                }
                TextButton(onClick = onAllowClick) {
                    Text(if (isPermanentlyDenied) "Open Settings" else "Allow")
                }
            }
        }
    }
}
