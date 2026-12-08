package com.example.galleryakio.ui.screens

import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.galleryakio.ui.navigateFrom
import com.example.galleryakio.ui.popFrom
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.example.galleryakio.ui.components.glassContent
import com.example.galleryakio.ui.components.glassIsDark
import com.example.galleryakio.ui.components.liquidGlass
import com.example.galleryakio.ui.theme.CqMono
import com.kyant.backdrop.Backdrop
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
private val CellShape = RoundedCornerShape(14.dp)
private val PillShape = RoundedCornerShape(50)

/** Height of the collapsed panel; the grid always leaves this much room at its end. */
private val COLLAPSED_HEIGHT = 60.dp
private val PANEL_MARGIN = 12.dp

private const val TAB_YEAR = 0
private const val TAB_MONTH = 1
private const val TAB_DAY = 2

/** Search tab → "BY DATE": photos and videos filtered by day, month, year or any mix of them. */
@Composable
fun DateSearchScreen(viewModel: GalleryViewModel, navController: NavController) {
    // This screen's back stack entry: it only navigates while it is the one on top.
    val here = LocalLifecycleOwner.current
    val library by viewModel.library.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var day by rememberSaveable { mutableStateOf<Int?>(null) }
    var month by rememberSaveable { mutableStateOf<Int?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(TAB_YEAR) }
    var expanded by rememberSaveable { mutableStateOf(true) }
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
    var panelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Scrolling down through results folds the panel into its summary bar, so the photos
    // get the screen; it stays folded until tapped (re-opening on every scroll up would
    // fight the user). The bar still shows the filter and the count.
    val collapseOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -6f) expanded = false
                return Offset.Zero
            }
        }
    }

    fun set(f: DateFilter) { day = f.day; month = f.month; year = f.year }

    GlassScaffold(
        title = "BY DATE",
        subtitle = when {
            results == null -> "…"
            filter.isEmpty -> "ANY TIME"
            else -> "${filter.describe()} · ${items.size}"
        },
        onBack = { navController.popFrom(here) },
        overlay = { backdrop ->
            if (!selection.active) {
                DatePanel(
                    backdrop = backdrop,
                    expanded = expanded,
                    onExpanded = { expanded = it },
                    tab = tab,
                    onTab = { tab = it },
                    filter = filter,
                    count = items.size,
                    years = years,
                    results = results,
                    onPick = ::set,
                    // Picking a value never switches tabs: only the user's own tap on a segment does.
                    onYear = { year = it },
                    onMonth = { month = it },
                    onDay = { day = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = PANEL_MARGIN, end = PANEL_MARGIN, bottom = PANEL_MARGIN)
                        .onSizeChanged { panelHeight = it.height },
                )
            }
        },
    ) { padding ->
        // Results scroll under the open panel and fold it; their end clears the folded bar.
        val gridBottom = COLLAPSED_HEIGHT + PANEL_MARGIN * 2 + navBottom
        val messageBottom = with(density) { panelHeight.toDp() } + PANEL_MARGIN + navBottom
        Box(Modifier.fillMaxSize().nestedScroll(collapseOnScroll)) {
            when {
                results == null -> CenteredMessage("Loading…", loading = true)
                filter.isEmpty -> CenteredMessage(
                    "Pick a year, month or day",
                    "Mix them freely: a whole date, every March, every 15th, or one year",
                    modifier = Modifier.padding(top = padding.calculateTopPadding(), bottom = messageBottom),
                )
                items.isEmpty() -> CenteredMessage(
                    "Nothing from ${filter.describe().lowercase()}",
                    "Faded choices have no photos with the rest of the filter",
                    modifier = Modifier.padding(top = padding.calculateTopPadding(), bottom = messageBottom),
                )
                else -> MediaGrid(
                    items = items,
                    columns = settings.gridColumns,
                    showDateHeaders = true,
                    dateFormat = settings.dateFormat,
                    selection = selection,
                    onOpen = {
                        viewModel.customList = items
                        navController.navigateFrom(here, Routes.photo(it.id, MediaSource.Custom))
                    },
                    favoriteIds = settings.favoriteIds,
                    darkMode = settings.darkMode,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = padding.calculateTopPadding(), bottom = gridBottom),
                )
            }
            SelectionActions(viewModel, selection, items, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Colours of the panel's content on its glass. */
private class PanelInk(val ink: Color, val onInk: Color) {
    val faint get() = ink.copy(alpha = 0.55f)
    val cell get() = ink.copy(alpha = 0.07f)
}

/**
 * The floating glass date panel: one glass surface (each glass costs a blur pass per frame,
 * so nothing inside is glass of its own), its content in its own layer so taps and the
 * tab slide redraw only the content, not the blur.
 */
@Composable
private fun DatePanel(
    backdrop: Backdrop,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    tab: Int,
    onTab: (Int) -> Unit,
    filter: DateFilter,
    count: Int,
    years: List<Int>,
    results: DateResults?,
    onPick: (DateFilter) -> Unit,
    onYear: (Int?) -> Unit,
    onMonth: (Int?) -> Unit,
    onDay: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = glassIsDark()
    val colors = PanelInk(glassContent(dark), if (dark) Color(0xFF121212) else Color.White)
    // Denser tint than the header's: the panel holds small text over moving photos.
    val tint = if (dark) Color(0xFF121212).copy(alpha = 0.66f) else Color(0xFFFAFAFA).copy(alpha = 0.74f)
    Column(
        modifier
            .fillMaxWidth()
            .liquidGlass(backdrop, dark, lensHeight = 10.dp, lensAmount = 18.dp, shape = PanelShape, blurRadius = 8.dp, surface = tint)
            .graphicsLayer()
            .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)),
    ) {
        if (!expanded) {
            SummaryBar(filter, count, colors, onOpen = { onExpanded(true) }, onClear = { onPick(DateFilter()) })
            return@Column
        }
        Column(Modifier.padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QuickRow(filter, colors, onPick, Modifier.weight(1f))
                IconTap(Icons.Rounded.KeyboardArrowDown, "Hide date filter", colors.ink) { onExpanded(false) }
                Spacer(Modifier.width(6.dp))
            }
            Segments(tab, filter, colors, onTab, Modifier.padding(horizontal = 12.dp))
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 6 * dir }) togetherWith
                        (fadeOut(tween(120)) + slideOutHorizontally(tween(220)) { -it / 6 * dir })
                },
                label = "date_tab",
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { t ->
                when (t) {
                    TAB_YEAR -> PickerSection("Pick a year", "ANY YEAR", filter.year != null, colors, onAny = { onYear(null) }) {
                        CellGrid(years, columns = if (years.size > 12) 5 else 4, colors) { y ->
                            Cell("$y", results?.yearCounts?.get(y) ?: 0, filter.year == y, colors, height = 52.dp) {
                                onYear(if (filter.year == y) null else y)
                            }
                        }
                    }
                    TAB_MONTH -> PickerSection("Pick a month", "ANY MONTH", filter.month != null, colors, onAny = { onMonth(null) }) {
                        CellGrid((1..12).toList(), columns = 4, colors) { m ->
                            Cell(MonthShort[m - 1], results?.monthCounts?.get(m) ?: 0, filter.month == m, colors, height = 52.dp) {
                                onMonth(if (filter.month == m) null else m)
                            }
                        }
                    }
                    else -> PickerSection(
                        if (filter.year != null && filter.month != null) "${MonthLong[filter.month - 1]} ${filter.year}" else "Pick a day of the month",
                        "ANY DAY", filter.day != null, colors, onAny = { onDay(null) },
                    ) {
                        DayCalendar(filter, results, colors, onDay)
                    }
                }
            }
        }
    }
}

/** Folded panel: what is filtered and how many match; tap to open, × to clear. */
@Composable
private fun SummaryBar(filter: DateFilter, count: Int, colors: PanelInk, onOpen: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(COLLAPSED_HEIGHT)
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.cell), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = colors.ink, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (filter.isEmpty) "PICK A DATE" else filter.describe(),
                fontFamily = CqMono, fontSize = 15.sp, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(if (filter.isEmpty) "Tap to choose year, month or day" else "$count items · tap to change", fontSize = 12.sp, color = colors.faint, maxLines = 1)
        }
        if (!filter.isEmpty) IconTap(Icons.Rounded.Close, "Clear date filter", colors.ink, onClear)
        IconTap(Icons.Rounded.KeyboardArrowUp, "Show date filter", colors.ink, onOpen)
    }
}

/** 48 dp round tap target around a 22 dp icon. */
@Composable
private fun IconTap(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** Shortcuts: today, this day in past years, this month, this year, clear. */
@Composable
private fun QuickRow(filter: DateFilter, colors: PanelInk, onPick: (DateFilter) -> Unit, modifier: Modifier = Modifier) {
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
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!filter.isEmpty) {
            item(key = "clear") { Chip("CLEAR", selected = false, colors = colors, icon = Icons.Rounded.Close) { onPick(DateFilter()) } }
        }
        items(presets, key = { it.first }) { (label, f) ->
            Chip(label, selected = filter == f, colors = colors) { onPick(if (filter == f) DateFilter() else f) }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, colors: PanelInk, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .height(40.dp)
            .clip(PillShape)
            .background(if (selected) colors.ink else Color.Transparent)
            .border(1.dp, if (selected) colors.ink else colors.ink.copy(alpha = 0.2f), PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) colors.onInk else colors.ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontFamily = CqMono, fontSize = 13.sp, color = if (selected) colors.onInk else colors.ink, maxLines = 1)
    }
}

/**
 * YEAR | MONTH | DAY. Each segment shows its current value, so the whole filter reads at a
 * glance, and picks which grid shows below. The highlight slides on the GPU.
 */
@Composable
private fun Segments(tab: Int, filter: DateFilter, colors: PanelInk, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val position by animateFloatAsState(tab.toFloat(), spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), label = "segment")
    val values = listOf(
        filter.year?.toString() ?: "ANY",
        filter.month?.let { MonthShort[it - 1] } ?: "ANY",
        filter.day?.toString() ?: "ANY",
    )
    val labels = listOf("YEAR", "MONTH", "DAY")
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cell)
            .padding(4.dp),
    ) {
        val segment = maxWidth / 3
        Box(
            Modifier
                .graphicsLayer { translationX = position * segment.toPx() }
                .width(segment)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.ink.copy(alpha = 0.14f))
                .border(0.75.dp, colors.ink.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { i, label ->
                val set = values[i] != "ANY"
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onTab(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(label, fontFamily = CqMono, fontSize = 10.sp, color = colors.faint)
                    Text(
                        values[i], fontFamily = CqMono, fontSize = 16.sp,
                        color = if (set) colors.ink else colors.ink.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}

/** A grid with a hint on the left and an explicit "any" button to undo this part. */
@Composable
private fun PickerSection(
    hint: String,
    anyLabel: String,
    hasValue: Boolean,
    colors: PanelInk,
    onAny: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(hint.uppercase(), fontFamily = CqMono, fontSize = 12.sp, color = colors.faint, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (hasValue) Chip(anyLabel, selected = false, colors = colors, icon = Icons.Rounded.Close, onClick = onAny)
        }
        content()
    }
}

/** Fixed columns of equal cells, so choices line up and nothing hides off-screen. */
@Composable
private fun <T> CellGrid(values: List<T>, columns: Int, colors: PanelInk, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        values.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { v -> Box(Modifier.weight(1f)) { cell(v) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Day picker. With a month and year chosen it is that month's real calendar (weekday
 * columns, the right number of days); otherwise days 1 to 31, matching that day of any month.
 */
@Composable
private fun DayCalendar(filter: DateFilter, results: DateResults?, colors: PanelInk, onDay: (Int?) -> Unit) {
    val y = filter.year
    val m = filter.month
    val (lead, length) = remember(y, m) {
        if (y != null && m != null) {
            val first = LocalDate.of(y, m, 1)
            (first.dayOfWeek.value - 1) to first.lengthOfMonth()
        } else 0 to 31
    }
    val cells: List<Int?> = remember(lead, length) { List(lead) { null } + (1..length).toList() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (y != null && m != null) {
            Row {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, fontFamily = CqMono, fontSize = 11.sp, color = colors.faint, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
        }
        CellGrid(cells, columns = 7, colors) { d ->
            if (d == null) Spacer(Modifier.height(44.dp))
            else DayCell(d, results?.dayCounts?.get(d) ?: 0, filter.day == d, colors) { onDay(if (filter.day == d) null else d) }
        }
    }
}

/** A day: its number, and a dot when it has photos. */
@Composable
private fun DayCell(day: Int, count: Int, selected: Boolean, colors: PanelInk, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (count == 0 && !selected) 0.32f else 1f)
            .clip(CellShape)
            .background(if (selected) colors.ink else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("$day", fontFamily = CqMono, fontSize = 15.sp, color = if (selected) colors.onInk else colors.ink)
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (count > 0) (if (selected) colors.onInk else colors.ink.copy(alpha = 0.7f)) else Color.Transparent),
        )
    }
}

/**
 * A year or month: its name and how many photos it would give with the rest of the filter.
 * Choices giving none fade back but stay tappable.
 */
@Composable
private fun Cell(label: String, count: Int, selected: Boolean, colors: PanelInk, height: Dp, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (count == 0 && !selected) 0.32f else 1f)
            .clip(CellShape)
            .background(if (selected) colors.ink else colors.cell)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, fontFamily = CqMono, fontSize = 15.sp, color = if (selected) colors.onInk else colors.ink, maxLines = 1)
        Text(
            if (count > 0) "$count" else "–",
            fontFamily = CqMono, fontSize = 11.sp, maxLines = 1,
            color = if (selected) colors.onInk.copy(alpha = 0.7f) else colors.faint,
        )
    }
}
