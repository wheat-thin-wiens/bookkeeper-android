package dev.bookkeeper.android.feature.auth

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

fun Context.hasLocalNetworkPermission(): Boolean =
    ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.ACCESS_LOCAL_NETWORK,
    ) == PackageManager.PERMISSION_GRANTED

fun Context.openAppSettings() {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ).apply {
        if (this@openAppSettings !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    startActivity(intent)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Stable
class LocalNetworkPermissionState(
    isGranted: Boolean,
    private val onRequestPermission: () -> Unit,
    private val onOpenSettings: () -> Unit,
) {
    var isGranted: Boolean by mutableStateOf(isGranted)
        internal set

    var hasRequested: Boolean by mutableStateOf(false)
        internal set

    var isPermanentlyDenied: Boolean by mutableStateOf(false)
        internal set

    fun requestPermission() {
        onRequestPermission()
    }

    fun openSettings() {
        onOpenSettings()
    }
}

@Composable
fun rememberLocalNetworkPermissionState(
    onResult: (granted: Boolean) -> Unit = {},
): LocalNetworkPermissionState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnResult by rememberUpdatedState(onResult)

    var shouldShowRationaleBeforeRequest by remember { mutableStateOf(false) }

    lateinit var state: LocalNetworkPermissionState

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val actuallyGranted = granted || context.hasLocalNetworkPermission()
        state.isGranted = actuallyGranted
        state.hasRequested = true
        if (actuallyGranted) {
            state.isPermanentlyDenied = false
        } else {
            val shouldShowAfter = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    Manifest.permission.ACCESS_LOCAL_NETWORK,
                )
            } ?: false
            state.isPermanentlyDenied = !shouldShowRationaleBeforeRequest && !shouldShowAfter
        }
        currentOnResult(actuallyGranted)
    }

    state = remember(context, launcher) {
        LocalNetworkPermissionState(
            isGranted = context.hasLocalNetworkPermission(),
            onRequestPermission = {
                if (context.hasLocalNetworkPermission()) {
                    state.isGranted = true
                    state.isPermanentlyDenied = false
                    currentOnResult(true)
                } else {
                    shouldShowRationaleBeforeRequest = activity?.let {
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            it,
                            Manifest.permission.ACCESS_LOCAL_NETWORK,
                        )
                    } ?: false
                    launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                }
            },
            onOpenSettings = { context.openAppSettings() },
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = context.hasLocalNetworkPermission()
                state.isGranted = granted
                if (granted) {
                    state.isPermanentlyDenied = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return state
}
