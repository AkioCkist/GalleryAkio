package com.example.galleryakio.ui.screens

import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.galleryakio.ui.navigateFrom
import com.example.galleryakio.ui.components.GlassDialog
import com.example.galleryakio.ui.components.GlassDialogButton
import com.example.galleryakio.ui.components.LocalGlassContent
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.galleryakio.data.MediaItem
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.MediaSource
import com.example.galleryakio.ui.Routes
import com.example.galleryakio.ui.components.MediaGrid
import com.example.galleryakio.ui.components.SelectionBar
import com.example.galleryakio.ui.components.SelectionState
import com.example.galleryakio.ui.components.rememberConsentLauncher
import com.example.galleryakio.ui.components.shareItems
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.LocalCustomColors

@Composable
fun PhotosScreen(viewModel: GalleryViewModel, navController: NavController) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selection = remember { SelectionState() }
    // Tells Android the launch is done once the library is on screen ("Fully drawn" in logcat):
    // the measure of how long opening the app takes, and what startup profiles optimize for.
    ReportDrawnWhen { !library.isLoading }

    when {
        library.isLoading -> CenteredMessage(loading = true, title = "Loading...", modifier = Modifier.padding(top = LocalHeaderPadding.current))
        library.visible.isEmpty() -> CenteredMessage(
            title = "No photos or videos found",
            subtitle = "Try adding some to your device.",
            modifier = Modifier.padding(top = LocalHeaderPadding.current),
        )
        else -> Box(Modifier.fillMaxSize()) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LocalHeaderPadding.current
            MediaGrid(
                items = library.visible,
                columns = settings.gridColumns,
                showDateHeaders = true,
                dateFormat = settings.dateFormat,
                selection = selection,
                onOpen = { navController.navigateFrom(here, Routes.photo(it.id, MediaSource.All)) },
                modifier = Modifier.fillMaxSize(),
                favoriteIds = settings.favoriteIds,
                darkMode = settings.darkMode,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = top, bottom = 100.dp),
            )
            SelectionActions(
                viewModel, selection, library.visible,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** Same grid as Photos, videos only, with a duration badge on each tile. */
@Composable
fun VideosScreen(viewModel: GalleryViewModel, navController: NavController) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selection = remember { SelectionState() }
    val videos = remember(library.visible) { library.visible.filter { it.isVideo } }

    when {
        library.isLoading -> CenteredMessage(loading = true, title = "Loading...", modifier = Modifier.padding(top = LocalHeaderPadding.current))
        videos.isEmpty() -> CenteredMessage(
            title = "No videos found",
            subtitle = "Videos you record or download will appear here.",
            modifier = Modifier.padding(top = LocalHeaderPadding.current),
        )
        else -> Box(Modifier.fillMaxSize()) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LocalHeaderPadding.current
            MediaGrid(
                items = videos,
                columns = settings.gridColumns,
                showDateHeaders = true,
                dateFormat = settings.dateFormat,
                selection = selection,
                onOpen = { navController.navigateFrom(here, Routes.photo(it.id, MediaSource.Videos)) },
                modifier = Modifier.fillMaxSize(),
                favoriteIds = settings.favoriteIds,
                darkMode = settings.darkMode,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = top, bottom = 100.dp),
            )
            SelectionActions(viewModel, selection, videos, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Selection bar plus trash confirmation, shared by Photos, album and favorites grids. */
@Composable
fun SelectionActions(
    viewModel: GalleryViewModel,
    selection: SelectionState,
    items: List<MediaItem>,
    modifier: Modifier = Modifier,
) {
    if (!selection.active) return
    val context = LocalContext.current
    var confirmTrash by remember { mutableStateOf(false) }
    val consent = rememberConsentLauncher { approved -> if (approved) selection.clear() }
    val selectedItems = items.filter { it.id in selection.selected }

    BackHandler { selection.clear() }

    SelectionBar(
        count = selection.selected.size,
        onCancel = selection::clear,
        onSelectAll = { selection.setAll(items.map { it.id }) },
        onShare = { shareItems(context, selectedItems) },
        onDelete = { confirmTrash = true },
        // Sits above the floating nav bar on the main tabs (0 elsewhere).
        bottomPadding = LocalBottomBarPadding.current,
    )

    if (confirmTrash) {
        GlassDialog(
            onDismiss = { confirmTrash = false },
            title = "MOVE TO TRASH?",
            buttons = {
                GlassDialogButton("Cancel", onClick = { confirmTrash = false })
                GlassDialogButton("Trash", color = Color(0xFFFF5A5A), onClick = {
                    confirmTrash = false
                    consent(viewModel.trashRequest(selectedItems))
                })
            },
        ) {
            Text(
                "Move ${selectedItems.size} item(s) to the trash. They can be restored for 30 days.",
                color = LocalGlassContent.current.copy(alpha = 0.75f), fontSize = 14.sp,
            )
        }
    }
}

@Composable
fun CenteredMessage(title: String, subtitle: String? = null, loading: Boolean = false, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loading) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
            }
            Text(title, fontFamily = CqMono, fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, fontSize = 13.sp, color = LocalCustomColors.current.unselectedItem)
            }
        }
    }
}
