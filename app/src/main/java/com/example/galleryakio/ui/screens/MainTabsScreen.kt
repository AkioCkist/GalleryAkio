package com.example.galleryakio.ui.screens

import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.galleryakio.ui.navigateFrom
import com.example.galleryakio.ui.components.GlassMenu
import com.example.galleryakio.ui.components.GlassMenuItem
import androidx.compose.foundation.background
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.galleryakio.R
import com.example.galleryakio.data.SortOrder
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.Routes
import com.example.galleryakio.ui.components.GlassNavBar
import com.example.galleryakio.ui.components.GlassNavButton
import com.example.galleryakio.ui.components.NAV_BAR_HEIGHT
import com.example.galleryakio.ui.components.NAV_BAR_MARGIN
import com.example.galleryakio.ui.components.NavTab
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.example.galleryakio.ui.components.BackdropSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.ui.graphics.Brush
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.LocalCustomColors
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.rounded.Search
import com.example.galleryakio.ui.components.GlassSearchBar
import com.example.galleryakio.ui.components.LocalGlassContent
import com.example.galleryakio.data.AlbumSortBy
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter

// One smooth, bounce-free motion for the Albums-tab buttons; the size spring settles on the
// same curve as the fade so nothing finishes early and snaps.
private val ButtonFade = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
private val ButtonScale = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
private val ButtonSize = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow,
    visibilityThreshold = IntSize.VisibilityThreshold,
)

private val Tabs = listOf(
    NavTab("PHOTOS", Icons.Outlined.Photo),
    NavTab("VIDEOS", Icons.Outlined.PlayCircle),
    NavTab("ALBUMS", Icons.Outlined.PhotoLibrary),
    NavTab("SEARCH", Icons.Outlined.Search),
)
private const val TAB_PHOTOS = 0
private const val TAB_VIDEOS = 1
private const val TAB_ALBUMS = 2

/** Space the tab pages leave at the top, below the status bar. */
val LocalHeaderPadding = staticCompositionLocalOf<Dp> { 0.dp }

/** Space the floating nav bar takes at the bottom, above the system navigation bar. */
val LocalBottomBarPadding = staticCompositionLocalOf<Dp> { 0.dp }

@Composable
fun MainTabsScreen(viewModel: GalleryViewModel, navController: NavController) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pager = rememberPagerState { Tabs.size }
    val scope = rememberCoroutineScope()
    val background = MaterialTheme.colorScheme.background
    // What the glass bar shows through: the tab pages, recorded into a layer each frame.
    val backdrop = rememberLayerBackdrop {
        drawRect(background)
        drawContent()
    }

    // The bar slides away while the user scrolls down through photos, and comes back when
    // they scroll up, tap empty space or change tab.
    var navVisible by remember { mutableStateOf(true) }
    val hideOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) navVisible = false else if (available.y > 6f) navVisible = true
                return Offset.Zero
            }
        }
    }
    // Album search lives here, not in the tab, so its glass bar floats outside the recorded layer.
    val albumSearch = remember { AlbumSearchState() }
    LaunchedEffect(pager.currentPage) {
        navVisible = true
        if (pager.currentPage != TAB_ALBUMS) albumSearch.close()
    }
    BackHandler(enabled = albumSearch.active) { albumSearch.close() }
    // The Albums buttons follow where the pager is going, not the page it passes: jumping
    // from Photos to Search scrolls through Albums, and keying on currentPage flashed them
    // in and out mid-move, shifting the bar under its sliding indicator. targetPage is the
    // destination from the first frame of a jump, so they also start showing at once when
    // Albums is the destination (waiting for settledPage made them appear late).
    val showAlbumButtons by remember { derivedStateOf { pager.targetPage == TAB_ALBUMS } }
    val hidden by animateFloatAsState(
        if (navVisible) 0f else 1f,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "nav_hidden",
    )
    val density = LocalDensity.current
    val navInset = WindowInsets.navigationBars.getBottom(density)

    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            // A tap nothing else used (a photo or button consumes its own) is a tap on empty space.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                    val up = waitForUpOrCancellation(PointerEventPass.Final)
                    if (up != null && !up.isConsumed) navVisible = true
                }
            },
    ) {
        CompositionLocalProvider(
            LocalHeaderPadding provides 4.dp,
            LocalBottomBarPadding provides NAV_BAR_HEIGHT + NAV_BAR_MARGIN,
        ) {
            // Only recorded while the bar is (partly) on screen: scrolling down slides it away,
            // and the grid then draws once per frame instead of also into the backdrop layer.
            BackdropSource(backdrop, enabled = { hidden < 1f || albumSearch.active }, modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().nestedScroll(hideOnScroll),
                // Only the visible tab stays composed: each tab is a full grid, and keeping a
                // second one alive doubled the work of coming back from the viewer.
                beyondViewportPageCount = 0,
            ) { page ->
                when (page) {
                    TAB_PHOTOS -> PhotosScreen(viewModel, navController)
                    TAB_VIDEOS -> VideosScreen(viewModel, navController)
                    TAB_ALBUMS -> AlbumsScreen(viewModel, navController, albumSearch)
                    else -> SearchScreen(viewModel, navController)
                }
            }
            }
        }
        // Content scrolls under the transparent status bar; fade it so the clock stays readable.
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(Brush.verticalGradient(listOf(background, background.copy(alpha = 0.7f)))),
        )
        if (albumSearch.active) {
            val library by viewModel.library.collectAsStateWithLifecycle()
            val matches = remember(library.albums, albumSearch.query) { albumSearch.filter(library.albums).size }
            GlassSearchBar(
                backdrop = backdrop,
                query = albumSearch.query,
                onQuery = { albumSearch.query = it },
                onClose = albumSearch::close,
                placeholder = "Search albums",
                trailing = if (albumSearch.query.isBlank()) null else "$matches/${library.albums.size}",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = NAV_BAR_MARGIN)
                // Slid on the GPU, fully below the screen edge when hidden.
                .graphicsLayer {
                    translationY = hidden * (size.height + NAV_BAR_MARGIN.toPx() + navInset)
                    alpha = 1f - hidden * 0.5f
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassNavBar(
                backdrop = backdrop,
                tabs = Tabs,
                position = { pager.currentPage + pager.currentPageOffsetFraction },
                onSelect = { scope.launch { pager.animateScrollToPage(it) } },
                darkMode = settings.darkMode,
            )
            // Beside the bar on the Albums tab, like the search button next to iOS's tab bar.
            // The gap in front of the buttons is inside the animated part, so it shrinks with
            // them: a Row spacing would stay until the last frame and then vanish in one jump.
            // No clip: clipping cut the glass shadows off until the end, where they popped in.
            AnimatedVisibility(
                visible = showAlbumButtons && !albumSearch.active,
                enter = fadeIn(ButtonFade) + scaleIn(ButtonScale, initialScale = 0.8f) +
                    expandHorizontally(ButtonSize, expandFrom = Alignment.Start, clip = false),
                exit = fadeOut(ButtonFade) + scaleOut(ButtonScale, targetScale = 0.8f) +
                    shrinkHorizontally(ButtonSize, shrinkTowards = Alignment.Start, clip = false),
            ) {
                Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassNavButton(backdrop, settings.darkMode, Icons.Rounded.Search, "Search albums", onClick = {
                        albumSearch.active = true
                        navVisible = true
                    })
                    AlbumSortButton(viewModel, backdrop, settings.darkMode)
                }
            }
            Spacer(Modifier.width(8.dp))
            ThreeDotMenu(viewModel, navController, pager.currentPage, backdrop, settings.darkMode)
        }
    }
}

/**
 * "Sort by" for the album list: a glass button beside the tab bar opening a glass menu.
 * Picking an option sorts by it; picking the current one again flips its direction.
 */
@Composable
private fun AlbumSortButton(viewModel: GalleryViewModel, backdrop: Backdrop, darkMode: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val current = settings.albumsSortBy
    val reversed = settings.albumsSortReversed
    val check = rememberVectorPainter(Icons.Rounded.Check)
    val blank = remember { ColorPainter(Color.Transparent) }
    Box {
        GlassNavButton(backdrop, darkMode, Icons.AutoMirrored.Rounded.Sort, "Sort albums", onClick = { expanded = true })
        GlassMenu(expanded = expanded, onDismiss = { expanded = false }, width = 260.dp) {
            Text(
                "SORT ALBUMS BY", fontFamily = CqMono, fontSize = 11.sp,
                color = LocalGlassContent.current.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 20.dp, top = 6.dp, bottom = 2.dp),
            )
            AlbumSortBy.entries.forEach { option ->
                val selected = option == current
                GlassMenuItem(
                    icon = if (selected) check else blank,
                    title = option.label,
                    subtitle = if (selected) option.direction(reversed) else null,
                ) {
                    viewModel.settingsRepo.setAlbumsSort(option, if (selected) !reversed else false)
                }
            }
            GlassMenuItem(
                icon = painterResource(if (reversed) R.drawable.order2 else R.drawable.order1),
                title = "REVERSE ORDER",
                subtitle = current.direction(!reversed),
            ) {
                viewModel.settingsRepo.setAlbumsSort(current, !reversed)
                expanded = false
            }
        }
    }
}

@Composable
private fun ThreeDotMenu(viewModel: GalleryViewModel, navController: NavController, tab: Int, backdrop: Backdrop, darkMode: Boolean) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    var expanded by remember { mutableStateOf(false) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Box {
        GlassNavButton(backdrop, darkMode, Icons.Rounded.MoreVert, "More options", onClick = { expanded = true })
        GlassMenu(expanded = expanded, onDismiss = { expanded = false }) {
            if (tab == TAB_PHOTOS || tab == TAB_VIDEOS) {
                val newest = settings.sortOrder == SortOrder.DESCENDING
                MenuEntry(
                    icon = if (newest) R.drawable.order1 else R.drawable.order2,
                    title = "SORT ORDER",
                    subtitle = if (newest) "NEWEST FIRST" else "OLDEST FIRST",
                ) {
                    viewModel.settingsRepo.setSortOrder(if (newest) SortOrder.ASCENDING else SortOrder.DESCENDING)
                    expanded = false
                }
            }
            if (tab == TAB_ALBUMS && settings.pinnedAlbums.isNotEmpty()) {
                MenuEntry(R.drawable.pinfill, "CLEAR PINS") { viewModel.settingsRepo.clearPinned(); expanded = false }
            }
            MenuEntry(R.drawable.fav123, "FAVORITES") { expanded = false; navController.navigateFrom(here, Routes.FAVORITES) }
            MenuEntry(R.drawable.del123, "TRASH") { expanded = false; navController.navigateFrom(here, Routes.TRASH) }
            MenuEntry(R.drawable.setting17, "SETTINGS") { expanded = false; navController.navigateFrom(here, Routes.SETTINGS) }
        }
    }
}

@Composable
private fun MenuEntry(icon: Int, title: String, subtitle: String? = null, onClick: () -> Unit) {
    GlassMenuItem(painterResource(icon), title, subtitle, onClick = onClick)
}
