package com.example.galleryakio.ui.screens

import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.galleryakio.ui.navigateFrom
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.galleryakio.R
import com.example.galleryakio.data.MediaItem
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.MediaSource
import com.example.galleryakio.ui.Routes
import com.example.galleryakio.ui.SearchViewModel
import com.example.galleryakio.ui.components.MediaThumbnail
import com.example.galleryakio.ui.components.formatSize
import com.example.galleryakio.ui.components.rememberCellSizePx
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.LocalCustomColors

@Composable
fun SearchScreen(galleryViewModel: GalleryViewModel, navController: NavController) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val search: SearchViewModel = viewModel()
    val library by galleryViewModel.library.collectAsStateWithLifecycle()
    val query by search.query.collectAsStateWithLifecycle()
    val results by search.results.collectAsStateWithLifecycle()

    LaunchedEffect(library.all, library.isLoading) {
        if (!library.isLoading) search.onLibrary(library.all)
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LocalHeaderPadding.current
    fun open(item: MediaItem, list: List<MediaItem>) {
        galleryViewModel.customList = list
        navController.navigateFrom(here, Routes.photo(item.id, MediaSource.Custom))
    }

    Column(Modifier.fillMaxSize().padding(top = top)) {
        SearchBar(query, onChange = { search.query.value = it }, onClear = { search.query.value = "" })
        if (query.isBlank()) {
            SearchHome(
                onAction = { route ->
                    when (route) {
                        "trash" -> navController.navigateFrom(here, Routes.TRASH)
                        "favorite" -> navController.navigateFrom(here, Routes.FAVORITES)
                        "date" -> navController.navigateFrom(here, Routes.DATE_SEARCH)
                    }
                },
            )
        } else {
            NameResultsList(results.byName, pending = results.query != query.trim(), ::open)
        }
    }
}

/** Port of the original SearchBar: 28 dp pill, dot-matrix "Search here" hint, clear button. */
@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, onClear: () -> Unit) {
    SearchField(
        query, onChange, onClear,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    )
}

/**
 * The search pill shared by the Search tab and the Albums tab. [onClear] runs on the
 * clear button, which also shows on an empty field when [alwaysShowClear] (to close it).
 */
@Composable
fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search here",
    focusRequester: FocusRequester? = null,
    alwaysShowClear: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val colors = LocalCustomColors.current
    Surface(
        color = colors.cardBackground,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, "Search", tint = colors.unselectedItem, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(placeholder, fontFamily = CqMono, fontSize = 16.sp, color = colors.unselectedItem, maxLines = 1)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onChange,
                    singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().let { if (focusRequester != null) it.focusRequester(focusRequester) else it },
                )
            }
            if (query.isNotEmpty() || alwaysShowClear) {
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, "Clear search", tint = colors.unselectedItem, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private data class ActionButton(val title: String, val icon: Int, val color: Color, val route: String)

// Colours from the original ActionButton list.
private val Actions = listOf(
    ActionButton("TRASH", R.drawable.del123, Color(0xFF925AFF), "trash"),
    ActionButton("FAVORITE", R.drawable.fav123, Color(0xFFFF2F5A), "favorite"),
)

@Composable
private fun SearchHome(onAction: (String) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Actions.forEach { action ->
                    ActionButtonItem(
                        action,
                        label = action.title,
                        onClick = { onAction(action.route) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item { DateSearchCard(onClick = { onAction("date") }) }
    }
}

/** Port of ActionButtonItem: 77 dp tall, 22 dp corners, coloured icon over a dot-matrix label. */
@Composable
private fun ActionButtonItem(action: ActionButton, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = LocalCustomColors.current.cardBackground,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier.height(77.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(40.dp).background(action.color, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(action.icon), action.title, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(label, fontFamily = CqMono, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
}

/** Entry to the date search screen: a wide card with a calendar circle. */
@Composable
private fun DateSearchCard(onClick: () -> Unit) {
    val colors = LocalCustomColors.current
    Surface(
        color = colors.cardBackground,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(Color(0xFFFF8A00), CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.date), "Search by date", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("SEARCH BY DATE", fontFamily = CqMono, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                Text("Day, month, year or a whole date", fontSize = 12.sp, color = colors.unselectedItem)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.unselectedItem, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = 180f })
        }
    }
}

/** One row per file, so the matched name is readable. */
@Composable
private fun NameResultsList(items: List<MediaItem>, pending: Boolean, onOpen: (MediaItem, List<MediaItem>) -> Unit) {
    val colors = LocalCustomColors.current
    val cellPx = rememberCellSizePx(5, LocalConfiguration.current.screenWidthDp)
    if (items.isEmpty()) {
        // Still searching is not the same as nothing found.
        if (!pending) CenteredMessage("No results found", "Try a file name, an extension like .png, or a folder")
        return
    }
    Text(
        "${items.size} RESULTS",
        fontFamily = CqMono, fontSize = 14.sp, color = colors.unselectedItem,
        modifier = Modifier.padding(horizontal = 21.dp, vertical = 8.dp),
    )
    LazyColumn(contentPadding = PaddingValues(bottom = 100.dp), modifier = Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(item, items) }.padding(horizontal = 21.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaThumbnail(item, cellPx, Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // Wrapped in full: the end of a name (its extension) is what people search for.
                    Text(item.displayName, fontFamily = CqMono, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${item.bucketName}  ·  ${formatSize(item.size)}", fontSize = 13.sp, color = colors.unselectedItem,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
