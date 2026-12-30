package dev.bookkeeper.android

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.bookkeeper.android.core.network.isLocalNetworkUrl
import dev.bookkeeper.android.core.ui.components.LoadingState
import dev.bookkeeper.android.feature.auth.AuthViewModel
import dev.bookkeeper.android.feature.auth.LoginScreen
import dev.bookkeeper.android.feature.auth.SettingsScreen
import dev.bookkeeper.android.feature.auth.rememberLocalNetworkPermissionState
import dev.bookkeeper.android.feature.book.BookDetailScreen
import dev.bookkeeper.android.feature.ingest.IngestScreen
import dev.bookkeeper.android.feature.ingest.IngestViewModel
import dev.bookkeeper.android.feature.library.CategoriesScreen
import dev.bookkeeper.android.feature.library.CategoryDetailScreen
import dev.bookkeeper.android.feature.library.LibraryScreen
import dev.bookkeeper.android.feature.reader.ReaderScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object CategoriesRoute

@Serializable
data class CategoryDetailRoute(val categoryId: String)

@Serializable
data object UploadRoute

@Serializable
data object SettingsRoute

@Serializable
data class BookDetailRoute(val bookId: String)

@Serializable
data class ReaderRoute(val bookId: String)

private const val TRANSITION_DURATION_MS = 300

private fun NavDestination?.isTopLevelRoute(): Boolean =
    this?.hasRoute<LibraryRoute>() == true ||
        this?.hasRoute<CategoriesRoute>() == true ||
        this?.hasRoute<UploadRoute>() == true ||
        this?.hasRoute<SettingsRoute>() == true

@Composable
fun BookkeeperAppShell(
    authViewModel: AuthViewModel = hiltViewModel(),
    ingestViewModel: IngestViewModel = hiltViewModel(),
) {
    val isAuthenticated by authViewModel.isAuthenticated.collectAsStateWithLifecycle()

    LaunchedEffect(isAuthenticated) {
        if (isAuthenticated == false) {
            ingestViewModel.resetQueue()
        }
    }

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
    val settingsState by authViewModel.settingsState.collectAsStateWithLifecycle()
    val serverUrl = settingsState.session.serverUrl
    val isLocalServer = remember(serverUrl) { isLocalNetworkUrl(serverUrl) }
    var autoPromptedLocalNetwork by remember(serverUrl) { mutableStateOf(false) }
    val localNetworkPermission = rememberLocalNetworkPermissionState()

    LaunchedEffect(isLocalServer, localNetworkPermission.isGranted, localNetworkPermission.hasRequested) {
        if (!isLocalServer || localNetworkPermission.isGranted) return@LaunchedEffect
        if (!autoPromptedLocalNetwork) {
            autoPromptedLocalNetwork = true
            localNetworkPermission.requestPermission()
        } else if (localNetworkPermission.hasRequested) {
            val result = snackbarHostState.showSnackbar(
                message = "Allow local network access to reach your Bookkeeper server.",
                actionLabel = if (localNetworkPermission.isPermanentlyDenied) "Settings" else "Allow",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                if (localNetworkPermission.isPermanentlyDenied) {
                    localNetworkPermission.openSettings()
                } else {
                    localNetworkPermission.requestPermission()
                }
            }
        }
    }

    val showBottomBar = destination.isTopLevelRoute()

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
                        selected = destination?.hasRoute<CategoriesRoute>() == true,
                        onClick = {
                            navController.navigate(CategoriesRoute) {
                                popUpTo(LibraryRoute)
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.Category, contentDescription = "Categories") },
                        label = { Text("Categories") },
                    )
                    NavigationBarItem(
                        selected = destination?.hasRoute<UploadRoute>() == true,
                        onClick = {
                            navController.navigate(UploadRoute) {
                                popUpTo(LibraryRoute)
                                launchSingleTop = true
                            }
                        },
                        icon = {
                            BadgedBox(
                                badge = {
                                    when {
                                        ingestState.activeUploadCount > 0 -> {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            ) {
                                                Text(ingestState.activeUploadCount.toString())
                                            }
                                        }
                                        ingestState.attentionCount > 0 -> {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                            ) {
                                                Text(ingestState.attentionCount.toString())
                                            }
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.CloudUpload, contentDescription = "Upload")
                            }
                        },
                        label = { Text("Upload") },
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
            enterTransition = {
                if (initialState.destination.isTopLevelRoute() && targetState.destination.isTopLevelRoute()) {
                    EnterTransition.None
                } else {
                    slideInHorizontally(animationSpec = tween(TRANSITION_DURATION_MS)) { fullWidth -> fullWidth }
                }
            },
            exitTransition = {
                if (initialState.destination.isTopLevelRoute() && targetState.destination.isTopLevelRoute()) {
                    ExitTransition.None
                } else {
                    slideOutHorizontally(animationSpec = tween(TRANSITION_DURATION_MS)) { fullWidth -> -fullWidth / 4 }
                }
            },
            popEnterTransition = {
                slideInHorizontally(animationSpec = tween(TRANSITION_DURATION_MS)) { fullWidth -> -fullWidth / 4 }
            },
            popExitTransition = {
                slideOutHorizontally(animationSpec = tween(TRANSITION_DURATION_MS)) { fullWidth -> fullWidth }
            },
        ) {
            composable<LibraryRoute> {
                LibraryScreen(
                    onBookClick = { bookId -> navController.navigate(BookDetailRoute(bookId)) },
                )
            }
            composable<CategoriesRoute> {
                CategoriesScreen(
                    onCategoryClick = { categoryId ->
                        navController.navigate(CategoryDetailRoute(categoryId))
                    },
                )
            }
            composable<CategoryDetailRoute> {
                CategoryDetailScreen(
                    onBack = { navController.popBackStack() },
                    onBookClick = { bookId -> navController.navigate(BookDetailRoute(bookId)) },
                )
            }
            composable<UploadRoute> {
                IngestScreen(
                    viewModel = ingestViewModel,
                    onViewBook = { bookId -> navController.navigate(BookDetailRoute(bookId)) },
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
}
