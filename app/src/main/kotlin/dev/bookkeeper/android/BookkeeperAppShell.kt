package dev.bookkeeper.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.bookkeeper.android.core.ui.components.LoadingState
import dev.bookkeeper.android.feature.auth.AuthViewModel
import dev.bookkeeper.android.feature.auth.LoginScreen
import dev.bookkeeper.android.feature.auth.SettingsScreen
import dev.bookkeeper.android.feature.book.BookDetailScreen
import dev.bookkeeper.android.feature.ingest.ImportPdfHighlightsDialog
import dev.bookkeeper.android.feature.ingest.IngestViewModel
import dev.bookkeeper.android.feature.library.LibraryScreen
import dev.bookkeeper.android.feature.reader.ReaderScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data class BookDetailRoute(val bookId: String)

@Serializable
data class ReaderRoute(val bookId: String)

@Composable
fun BookkeeperAppShell(
    authViewModel: AuthViewModel = hiltViewModel(),
    ingestViewModel: IngestViewModel = hiltViewModel(),
) {
    val isAuthenticated by authViewModel.isAuthenticated.collectAsStateWithLifecycle()

    when (isAuthenticated) {
        null -> LoadingState()
        false -> LoginScreen(viewModel = authViewModel)
        true -> AuthenticatedApp(
            authViewModel = authViewModel,
            ingestViewModel = ingestViewModel,
        )
    }
}

@Composable
private fun AuthenticatedApp(
    authViewModel: AuthViewModel,
    ingestViewModel: IngestViewModel,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }
    val ingestState by ingestViewModel.uiState.collectAsStateWithLifecycle()

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            ingestViewModel.uploadDocument(uri)
        }
    }

    LaunchedEffect(ingestState.statusMessage, ingestState.error) {
        val message = ingestState.error ?: ingestState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        ingestViewModel.clearMessage()
    }

    val showBottomBar = destination?.hasRoute<LibraryRoute>() == true ||
        destination?.hasRoute<SettingsRoute>() == true

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = destination?.hasRoute<LibraryRoute>() == true,
                        onClick = {
                            navController.navigate(LibraryRoute) {
                                popUpTo(LibraryRoute) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.AutoStories, contentDescription = "Library") },
                        label = { Text("Library") },
                    )
                    NavigationBarItem(
                        selected = destination?.hasRoute<SettingsRoute>() == true,
                        onClick = {
                            navController.navigate(SettingsRoute) {
                                popUpTo(LibraryRoute)
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = LibraryRoute,
            modifier = if (showBottomBar) Modifier.padding(bottom = innerPadding.calculateBottomPadding()) else Modifier,
        ) {
            composable<LibraryRoute> {
                LibraryScreen(
                    onBookClick = { bookId -> navController.navigate(BookDetailRoute(bookId)) },
                    onUploadClick = {
                        documentPicker.launch(arrayOf("application/pdf", "application/epub+zip"))
                    },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(viewModel = authViewModel)
            }
            composable<BookDetailRoute> {
                BookDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { bookId -> navController.navigate(ReaderRoute(bookId)) },
                )
            }
            composable<ReaderRoute> {
                ReaderScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }

    if (ingestState.pendingHighlightImportBookId != null && ingestState.embeddedHighlightCount > 0) {
        ImportPdfHighlightsDialog(
            highlightCount = ingestState.embeddedHighlightCount,
            onConfirm = ingestViewModel::importEmbeddedHighlights,
            onDismiss = ingestViewModel::dismissHighlightPrompt,
        )
    }
}
