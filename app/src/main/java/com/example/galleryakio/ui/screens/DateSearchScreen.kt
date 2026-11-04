package com.example.galleryakio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import com.example.galleryakio.ui.components.glassContent
import com.example.galleryakio.ui.components.glassIsDark
import com.example.galleryakio.ui.components.liquidGlass
import com.kyant.backdrop.Backdrop
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.galleryakio.data.MediaItem
import com.example.galleryakio.ui.GalleryViewModel
import com.example.galleryakio.ui.MediaSource
import com.example.galleryakio.ui.Routes
import com.example.galleryakio.ui.components.GlassScaffold
import com.example.galleryakio.ui.components.MediaGrid
import com.example.galleryakio.ui.components.SelectionState
import com.example.galleryakio.ui.theme.CqMono
import com.example.galleryakio.ui.theme.LocalCustomColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val MonthShort = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
private val MonthLong = listOf(
    "JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
    "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER",
)

/**
 * Any mix of day, month and year; null means "any". So 15/3/2024 is one date, 15 alone
 * is the 15th of every month, March alone is every March, 2024 alone is the whole year.
 */
data class DateFilter(val day: Int? = null, val month: Int? = null, val year: Int? = null) {
    val isEmpty get() = day == null && month == null && year == null

    fun matches(d: Int, m: Int, y: Int) =
        (day == null || day == d) && (month == null || month == m) && (year == null || year == y)

    fun describe(): String = when {
        isEmpty -> "ANY TIME"
        day != null && month != null && year != null -> "$day ${MonthLong[month - 1]} $year"
        day != null && month != null -> "$day ${MonthLong[month - 1]} · EVERY YEAR"
        month != null && year != null -> "${MonthLong[month - 1]} $year"
        day != null && year != null -> "DAY $day OF EVERY MONTH · $year"
        day != null -> "DAY $day OF EVERY MONTH"
        month != null -> "${MonthLong[month - 1]} · EVERY YEAR"
        else -> "$year"
    }
}

/** Day, month and year of each item's capture date, in the phone's time zone. */
private class DateIndex(val items: List<MediaItem>, val days: IntArray, val months: IntArray, val years: IntArray) {
    companion object {
        fun build(all: List<MediaItem>): DateIndex {
            val items = all.sortedByDescending { it.dateTaken }
            val zone = ZoneId.systemDefault()
            val days = IntArray(items.size)
            val months = IntArray(items.size)
            val years = IntArray(items.size)
            items.forEachIndexed { i, item ->
                val date = Instant.ofEpochMilli(item.dateTaken).atZone(zone).toLocalDate()
                days[i] = date.dayOfMonth
                months[i] = date.monthValue
                years[i] = date.year
            }
            return DateIndex(items, days, months, years)
        }
    }
}

/** What the screen shows for one filter: the matches, and how many each chip would give. */
private class DateResults(
    val items: List<MediaItem>,
    val yearCounts: Map<Int, Int>,
    val monthCounts: IntArray,
    val dayCounts: IntArray,
)

private fun DateIndex.query(f: DateFilter): DateResults {
    val matched = ArrayList<MediaItem>()
    val yearCounts = HashMap<Int, Int>()
    val monthCounts = IntArray(13)
    val dayCounts = IntArray(32)
    for (i in items.indices) {
        val d = days[i]; val m = months[i]; val y = years[i]
        val dayOk = f.day == null || f.day == d
        val monthOk = f.month == null || f.month == m
        val yearOk = f.year == null || f.year == y
        // Each chip row counts what it would match with the other two rows as they are.
        if (dayOk && monthOk) yearCounts[y] = (yearCounts[y] ?: 0) + 1
        if (dayOk && yearOk) monthCounts[m]++
        if (monthOk && yearOk) dayCounts[d]++
        if (dayOk && monthOk && yearOk) matched += items[i]
    }
    return DateResults(matched, yearCounts, monthCounts, dayCounts)
}

private val PanelShape = RoundedCornerShape(28.dp)
private val ChipShape = RoundedCornerShape(50)

/** Search tab → "BY DATE": photos and videos filtered by day, month, year or any mix of them. */
@Composable
fun DateSearchScreen(viewModel: GalleryViewModel, navController: NavController) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var day by rememberSaveable { mutableStateOf<Int?>(null) }
    var month by rememberSaveable { mutableStateOf<Int?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    val filter = DateFilter(day, month, year)

    val index by produceState<DateIndex?>(null, library.all) {
        value = withContext(Dispatchers.Default) { DateIndex.build(library.all) }
    }
    val results by produceState<DateResults?>(null, index, filter) {
        val idx = index ?: return@produceState
        value = withContext(Dispatchers.Default) { idx.query(filter) }
    }
    val years = remember(index) { index?.years?.distinct()?.sortedDescending().orEmpty() }
    val selection = remember { SelectionState() }
    val items = results?.items.orEmpty()
    // The grid scrolls under the floating panel; it pads its end by the panel's height.
    var panelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // Like the tab bar: the panel slides away while scrolling down through results and comes
    // back on scroll up or a filter change. Once fully away it leaves composition, so the
    // grid no longer pays for its blur on every scroll frame.
    var panelShown by remember { mutableStateOf(true) }
    val hideOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) panelShown = false else if (available.y > 6f) panelShown = true
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(filter) { panelShown = true }
    val hidden = animateFloatAsState(
        if (panelShown) 0f else 1f,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "date_panel_hidden",
    )
    val panelGone by remember { derivedStateOf { hidden.value >= 1f } }
    val navInset = WindowInsets.navigationBars.getBottom(density)

    fun set(f: DateFilter) { day = f.day; month = f.month; year = f.year }

    GlassScaffold(
        title = "BY DATE",
        subtitle = when {
            results == null -> "…"
            filter.isEmpty -> "ANY TIME"
            else -> "${filter.describe()} · ${items.size}"
        },
        onBack = { navController.popBackStack() },
        overlay = { backdrop ->
            // One glass for the whole panel: each glass surface costs a blur pass per frame,
            // so the chips inside are plain drawing, not glass of their own.
            if (!selection.active && !panelGone) {
                DatePanel(
                    backdrop = backdrop,
                    filter = filter,
                    years = years,
                    results = results,
                    onPick = ::set,
                    onDay = { day = it },
                    onMonth = { month = it },
                    onYear = { year = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                        .onSizeChanged { panelHeight = it.height }
                        // Slid on the GPU, read only while drawing.
                        .graphicsLayer { translationY = hidden.value * (size.height + 12.dp.toPx() + navInset) },
                )
            }
        },
    ) { padding ->
        val bottom = with(density) { panelHeight.toDp() } + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(Modifier.fillMaxSize().nestedScroll(hideOnScroll)) {
            when {
                results == null -> CenteredMessage("Loading…", loading = true)
                filter.isEmpty -> CenteredMessage(
                    "Pick a day, month or year",
                    "Mix them freely: a whole date, every March, every 15th, or one year",
                    modifier = Modifier.padding(bottom = bottom),
                )
                items.isEmpty() -> CenteredMessage(
                    "Nothing from ${filter.describe().lowercase()}",
                    "Chips with a number still have photos",
                    modifier = Modifier.padding(bottom = bottom),
                )
                else -> MediaGrid(
                    items = items,
                    columns = settings.gridColumns,
                    showDateHeaders = true,
                    dateFormat = settings.dateFormat,
                    selection = selection,
                    onOpen = {
                        viewModel.customList = items
                        navController.navigate(Routes.photo(it.id, MediaSource.Custom))
                    },
                    favoriteIds = settings.favoriteIds,
                    darkMode = settings.darkMode,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = padding.calculateTopPadding(), bottom = bottom),
                )
            }
            SelectionActions(viewModel, selection, items, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** The floating glass filter panel: shortcuts, then YEAR, MONTH and DAY rows. */
@Composable
private fun DatePanel(
    backdrop: Backdrop,
    filter: DateFilter,
    years: List<Int>,
    results: DateResults?,
    onPick: (DateFilter) -> Unit,
    onDay: (Int?) -> Unit,
    onMonth: (Int?) -> Unit,
    onYear: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = glassIsDark()
    val ink = glassContent(dark)
    // Denser tint than the header's: the panel is full of small text over moving photos.
    val tint = if (dark) Color(0xFF121212).copy(alpha = 0.62f) else Color(0xFFFAFAFA).copy(alpha = 0.7f)
    Column(
        modifier
            .fillMaxWidth()
            .liquidGlass(backdrop, dark, lensHeight = 10.dp, lensAmount = 18.dp, shape = PanelShape, blurRadius = 8.dp, surface = tint)
            // Chips scroll and change in their own layer, so the blur below is not redone.
            .graphicsLayer()
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        QuickRow(filter, ink, onPick)
        ChipRow("YEAR", ink, any = filter.year == null, onAny = { onYear(null) }) {
            items(years, key = { it }) { y ->
                DateChip("$y", results?.yearCounts?.get(y) ?: 0, filter.year == y, ink) { onYear(if (filter.year == y) null else y) }
            }
        }
        ChipRow("MONTH", ink, any = filter.month == null, onAny = { onMonth(null) }) {
            items((1..12).toList(), key = { it }) { m ->
                DateChip(MonthShort[m - 1], results?.monthCounts?.get(m) ?: 0, filter.month == m, ink) { onMonth(if (filter.month == m) null else m) }
            }
        }
        ChipRow("DAY", ink, any = filter.day == null, onAny = { onDay(null) }) {
            items((1..31).toList(), key = { it }) { d ->
                DateChip("$d", results?.dayCounts?.get(d) ?: 0, filter.day == d, ink, compact = true) { onDay(if (filter.day == d) null else d) }
            }
        }
    }
}

/** Shortcuts: today, this day in past years, this month, this year, clear. */
@Composable
private fun QuickRow(filter: DateFilter, ink: Color, onPick: (DateFilter) -> Unit) {
    val today = remember { LocalDate.now() }
    val presets = remember(today) {
        listOf(
            "TODAY" to DateFilter(today.dayOfMonth, today.monthValue, today.year),
            "ON THIS DAY" to DateFilter(today.dayOfMonth, today.monthValue, null),
            "THIS MONTH" to DateFilter(null, today.monthValue, today.year),
            "THIS YEAR" to DateFilter(null, null, today.year),
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(presets, key = { it.first }) { (label, f) ->
            Pill(label, selected = filter == f, ink = ink, outlined = true) { onPick(if (filter == f) DateFilter() else f) }
        }
        if (!filter.isEmpty) {
            item(key = "clear") { Pill("CLEAR", selected = false, ink = ink, outlined = true) { onPick(DateFilter()) } }
        }
    }
}

/** A labelled row: "ANY" first, then the [content] chips. */
@Composable
private fun ChipRow(
    label: String,
    ink: Color,
    any: Boolean,
    onAny: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, fontFamily = CqMono, fontSize = 11.sp, color = ink.copy(alpha = 0.55f),
            modifier = Modifier.padding(start = 16.dp).width(50.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "any") { Pill("ANY", selected = any, ink = ink, onClick = onAny) }
            content()
        }
    }
}

@Composable
private fun DateChip(label: String, count: Int, selected: Boolean, ink: Color, compact: Boolean = false, onClick: () -> Unit) {
    // A chip that would match nothing stays tappable (to pick it anyway) but fades back.
    Pill(
        label,
        selected = selected,
        ink = ink,
        count = count.takeIf { !compact && it > 0 },
        modifier = Modifier.alpha(if (count == 0 && !selected) 0.35f else 1f).let { if (compact) it.widthIn(min = 38.dp) else it },
        onClick = onClick,
    )
}

// The nav bar's selection capsule: a lighter pane on the glass with its own rim.
private val SelectedFill = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.14f)))
private val SelectedRim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.18f)))

@Composable
private fun Pill(
    label: String,
    selected: Boolean,
    ink: Color,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val dark = ink.luminance() > 0.5f
    val base = modifier
        .height(32.dp)
        .clip(ChipShape)
    val styled = when {
        // On light glass the white capsule barely shows, so it gets a faint dark pane instead.
        selected && dark -> base.background(SelectedFill, ChipShape).border(0.75.dp, SelectedRim, ChipShape)
        selected -> base.background(ink.copy(alpha = 0.12f), ChipShape).border(0.75.dp, ink.copy(alpha = 0.25f), ChipShape)
        outlined -> base.border(0.75.dp, ink.copy(alpha = 0.22f), ChipShape)
        else -> base
    }
    Row(
        styled
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            label, fontFamily = CqMono, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1,
            color = if (selected) ink else ink.copy(alpha = 0.8f),
        )
        if (count != null) {
            Spacer(Modifier.width(5.dp))
            Text("$count", fontFamily = CqMono, fontSize = 10.sp, color = ink.copy(alpha = 0.5f))
        }
    }
}
