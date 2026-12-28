package dev.bookkeeper.android.feature.reader

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import dev.bookkeeper.android.core.ui.components.ErrorBanner
import dev.bookkeeper.android.core.ui.components.LoadingState
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderView(
    file: File,
    title: String,
    onBack: () -> Unit,
    onLocationChanged: (location: String, progress: Float) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    var publication by remember(file.absolutePath) { mutableStateOf<Publication?>(null) }
    var errorMessage by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    val containerId = remember { View.generateViewId() }

    LaunchedEffect(file.absolutePath) {
        val httpClient = DefaultHttpClient()
        val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
        val parser = DefaultPublicationParser(context, httpClient, assetRetriever, pdfFactory = null)
        val opener = PublicationOpener(parser)

        val url = file.toUrl(isDirectory = false)
        val asset = assetRetriever.retrieve(url).getOrElse { err ->
            errorMessage = "Failed to open EPUB asset: ${err.message}"
            return@LaunchedEffect
        }
        val pub = opener.open(asset, allowUserInteraction = false).getOrElse { err ->
            errorMessage = "Failed to parse EPUB: ${err.message}"
            return@LaunchedEffect
        }
        publication = pub
    }

    DisposableEffect(publication) {
        onDispose {
            publication?.close()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                errorMessage != null -> ErrorBanner(message = errorMessage!!)
                publication == null -> LoadingState()
                activity == null -> ErrorBanner(message = "EPUB reader requires a FragmentActivity host")
                else -> {
                    val pub = publication!!
                    val fragmentTag = remember(file.absolutePath) { "epub_nav_${file.name.hashCode()}" }

                    AndroidView(
                        factory = { ctx ->
                            FragmentContainerView(ctx).apply { id = containerId }
                        },
                        update = {
                            val fm = activity.supportFragmentManager
                            if (fm.findFragmentByTag(fragmentTag) == null) {
                                val factory = EpubNavigatorFactory(pub).createFragmentFactory(
                                    initialLocator = null,
                                )
                                fm.fragmentFactory = factory
                                val fragment = factory.instantiate(
                                    activity.classLoader,
                                    EpubNavigatorFragment::class.java.name,
                                ) as EpubNavigatorFragment
                                fm.commitNow {
                                    replace(containerId, fragment, fragmentTag)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    LaunchedEffect(pub, fragmentTag) {
                        val fm = activity.supportFragmentManager
                        val fragment = fm.findFragmentByTag(fragmentTag) as? EpubNavigatorFragment
                        fragment?.currentLocator?.collect { locator ->
                            val progression = locator.locations.totalProgression?.toFloat()
                                ?: locator.locations.progression?.toFloat()
                                ?: 0f
                            val locationKey = locator.href.toString()
                            onLocationChanged(locationKey, progression)
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
