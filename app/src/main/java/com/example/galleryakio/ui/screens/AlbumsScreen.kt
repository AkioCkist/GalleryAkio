package com.example.galleryakio.ui.screens

import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.galleryakio.ui.navigateFrom
import com.example.galleryakio.ui.popFrom
import com.example.galleryakio.ui.components.GlassScaffold
import com.example.galleryakio.ui.components.GlassCircleButton
import com.example.galleryakio.ui.components.GlassMenu
import com.example.galleryakio.ui.components.GlassMenuItem
import com.example.galleryakio.ui.components.GLASS_HEADER_SIZE
import com.example.galleryakio.ui.components.glassIsDark
import com.example.galleryakio.ui.components.gridPadding
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.galleryakio.R
import com.example.galleryakio.data.Album
import com.example.galleryakio.data.SortOrder
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.MediaSource
import com.example.galleryakio.ui.Routes
import com.example.galleryakio.ui.components.MediaGrid
import com.example.galleryakio.ui.components.MediaThumbnail
import com.example.galleryakio.ui.components.SelectionState
import com.example.galleryakio.ui.components.rememberCellSizePx
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.LocalCustomColors
import com.example.galleryakio.data.normalizeForSearch
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Stable

@Composable
fun AlbumsScreen(viewModel: GalleryViewModel, navController: NavController, search: AlbumSearchState) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()

    val headerPad = LocalHeaderPadding.current
    val query = search.query
    val albums = remember(library.albums, query) { search.filter(library.albums) }

    when {
        library.isLoading -> CenteredMessage(loading = true, title = "Loading albums...", modifier = Modifier.padding(top = headerPad))
        library.albums.isEmpty() -> CenteredMessage(
            title = "No albums found",
            subtitle = "Try adding some photos or videos to your device.",
            modifier = Modifier.padding(top = headerPad),
        )
        // Port of AlbumsScreenContent: rows of two square cards, 21 dp side margins.
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 21.dp),
            contentPadding = PaddingValues(
                // Room for the floating glass search bar while it is open.
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + headerPad +
                    if (search.active) GLASS_HEADER_SIZE + 12.dp else 0.dp,
                bottom = 100.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (albums.isEmpty()) {
                item(key = "albums_empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No albums match \"${query.trim()}\"", fontFamily = CqMono, fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground)
                        Spacer(Modifier.height(6.dp))
                        Text("Try another part of the name", fontSize = 13.sp, color = LocalCustomColors.current.unselectedItem)
                    }
                }
            }
            items(albums.chunked(2), key = { row -> row.first().relativePath }) { row ->
                Row(Modifier.fillMaxWidth().animateItem(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    row.forEach { album ->
                        AlbumCard(
                            album = album,
                            onClick = { navController.navigateFrom(here, Routes.album(album.relativePath)) },
                            onLongClick = { viewModel.settingsRepo.togglePinned(album.relativePath) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Albums-tab search, kept by [MainTabsScreen] so its glass bar floats outside the recorded layer. */
@Stable
class AlbumSearchState {
    var active by mutableStateOf(false)
    var query by mutableStateOf("")

    fun close() { active = false; query = "" }

    /** Albums whose name contains the query, ignoring case and Vietnamese accents. */
    fun filter(albums: List<Album>): List<Album> {
        val q = normalizeForSearch(query.trim())
        return if (q.isEmpty()) albums else albums.filter { normalizeForSearch(it.name).contains(q) }
    }
}

/**
 * Covers decode at the 512 thumbnail size, not the card's ~540 px. That size goes through
 * ThumbnailFetcher and its disk cache (1 MB bitmaps); the 1024 size decoded the original
 * file every time with no disk cache (4 MB bitmaps), so covers pushed out of memory by the
 * Photos grid came back blank and re-decoded, and their texture uploads made scrolling jerky.
 */
private const val ALBUM_COVER_PX = 512

/** Port of AnimatedAlbumCard: 24 dp rounded square, name and count over a bottom gradient. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(album: Album, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 10000f), label = "album_scale")
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = LocalCustomColors.current.cardBackground),
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            ),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (album.cover != null) {
                MediaThumbnail(album.cover, ALBUM_COVER_PX, Modifier.fillMaxSize())
            } else {
                Text(
                    "No thumbnail", color = Color.White.copy(alpha = 0.6f), fontFamily = CqMono,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 12.dp, bottom = 15.dp)) {
                Text(
                    album.name.uppercase(),
                    color = Color.White, fontSize = 18.sp, fontFamily = CqMono,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    album.itemCount.toString(),
                    color = Color.White.copy(alpha = 0.9f), fontSize = 18.sp, fontFamily = CqMono,
                )
            }
            if (album.isPinned) {
                Icon(
                    painterResource(R.drawable.pinfill), "Pinned",
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(viewModel: GalleryViewModel, navController: NavController, relativePath: String) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val album = library.albums.firstOrNull { it.relativePath == relativePath }
    val items = remember(library.all, relativePath, settings.albumSortOrder) {
        viewModel.albumItems(relativePath, settings.albumSortOrder)
    }
    val selection = remember { SelectionState() }
    var menu by remember { mutableStateOf(false) }

    GlassScaffold(
        title = (album?.name ?: "Album").uppercase(),
        subtitle = "${items.size} items",
        onBack = { navController.popFrom(here) },
        actions = { backdrop ->
            Box {
                GlassCircleButton(backdrop, glassIsDark(), Icons.Filled.MoreVert, "More options", onClick = { menu = true }, size = GLASS_HEADER_SIZE)
                GlassMenu(expanded = menu, onDismiss = { menu = false }) {
                    val newest = settings.albumSortOrder == SortOrder.DESCENDING
                    GlassMenuItem(painterResource(if (newest) R.drawable.order2 else R.drawable.order1), if (newest) "OLDEST FIRST" else "NEWEST FIRST") {
                        menu = false
                        viewModel.settingsRepo.setAlbumSortOrder(if (newest) SortOrder.ASCENDING else SortOrder.DESCENDING)
                    }
                    GlassMenuItem(painterResource(R.drawable.date), if (settings.albumShowDates) "HIDE DATES" else "SHOW DATES") {
                        menu = false
                        viewModel.settingsRepo.setAlbumShowDates(!settings.albumShowDates)
                    }
                    GlassMenuItem(painterResource(R.drawable.pinfill), if (album?.isPinned == true) "UNPIN ALBUM" else "PIN ALBUM") {
                        menu = false
                        viewModel.settingsRepo.togglePinned(relativePath)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (items.isEmpty() && !library.isLoading) {
                CenteredMessage("No items in this album")
            } else {
                MediaGrid(
                    items = items,
                    columns = settings.gridColumns,
                    showDateHeaders = settings.albumShowDates,
                    dateFormat = settings.dateFormat,
                    selection = selection,
                    onOpen = { navController.navigateFrom(here, Routes.photo(it.id, MediaSource.Album(relativePath))) },
                    modifier = Modifier.fillMaxSize(),
                    favoriteIds = settings.favoriteIds,
                    darkMode = settings.darkMode,
                    contentPadding = gridPadding(padding.calculateTopPadding()),
                )
            }
            SelectionActions(viewModel, selection, items, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(viewModel: GalleryViewModel, navController: NavController) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val items = remember(library.all, settings.favoriteIds) { viewModel.favorites() }
    val selection = remember { SelectionState() }

    GlassScaffold(title = "FAVORITES", onBack = { navController.popFrom(here) }) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (items.isEmpty()) {
                CenteredMessage("No favorites yet", "Tap the heart while viewing a photo.")
            } else {
                MediaGrid(
                    items = items,
                    columns = settings.gridColumns,
                    showDateHeaders = false,
                    dateFormat = settings.dateFormat,
                    selection = selection,
                    onOpen = { navController.navigateFrom(here, Routes.photo(it.id, MediaSource.Favorites)) },
                    modifier = Modifier.fillMaxSize(),
                    favoriteIds = settings.favoriteIds,
                    darkMode = settings.darkMode,
                    contentPadding = gridPadding(padding.calculateTopPadding()),
                )
            }
            SelectionActions(viewModel, selection, items, Modifier.align(Alignment.BottomCenter))
        }
    }
}
