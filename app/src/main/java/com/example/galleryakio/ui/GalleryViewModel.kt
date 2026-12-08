package com.example.galleryakio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.galleryakio.GalleryApplication
import com.example.galleryakio.data.Album
import com.example.galleryakio.data.GallerySettings
import com.example.galleryakio.data.MediaItem
import com.example.galleryakio.data.traced
import com.example.galleryakio.data.SortOption
import com.example.galleryakio.data.SortOrder
import com.example.galleryakio.data.FolderSortBy
import com.example.galleryakio.data.StoreLocation
import com.example.galleryakio.data.locateInMediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.random.Random

data class LibraryState(
    val isLoading: Boolean = true,
    /** Every item, newest first, before user filters. */
    val all: List<MediaItem> = emptyList(),
    /** [all] after media-type filters and sort settings: what the Photos tab shows. */
    val visible: List<MediaItem> = emptyList(),
    val albums: List<Album> = emptyList(),
)

/** A file another app opened with this one; a fresh object per open, so opening the same file again still navigates. */
class ExternalOpen(val item: MediaItem, val location: StoreLocation?)

private val digits = Regex("\\d+|\\D+")

/** "2.jpg" before "10.jpg", case ignored. */
private val naturalNameOrder = Comparator<MediaItem> { a, b ->
    val x = digits.findAll(a.displayName.lowercase()).map { it.value }.toList()
    val y = digits.findAll(b.displayName.lowercase()).map { it.value }.toList()
    for (i in 0 until minOf(x.size, y.size)) {
        val p = x[i]
        val q = y[i]
        val c = if (p[0].isDigit() && q[0].isDigit()) {
            val pn = p.trimStart('0')
            val qn = q.trimStart('0')
            if (pn.length != qn.length) pn.length - qn.length else pn.compareTo(qn)
        } else p.compareTo(q)
        if (c != 0) return@Comparator c
    }
    x.size - y.size
}

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val gallery = app as GalleryApplication
    private val media = gallery.mediaRepository
    val settingsRepo = gallery.settingsRepository
    val settings: StateFlow<GallerySettings> = settingsRepo.settings

    private val raw = MutableStateFlow<List<MediaItem>?>(null)
    private val _trash = MutableStateFlow<List<MediaItem>>(emptyList())
    val trash: StateFlow<List<MediaItem>> = _trash.asStateFlow()

    /** Shuffle seed for [SortOption.RANDOM]; changes only on explicit reshuffle. */
    private val randomSeed = MutableStateFlow(Random.nextLong())

    /** Only the settings that change what the library shows; grid columns, theme etc. don't re-sort it. */
    private data class LibraryOptions(
        val filters: Set<com.example.galleryakio.data.MediaFilterType>,
        val sortOption: SortOption,
        val sortOrder: SortOrder,
        val pinned: List<String>,
        val albumsSortBy: com.example.galleryakio.data.AlbumSortBy,
        val albumsSortReversed: Boolean,
    )

    val library: StateFlow<LibraryState> = combine(
        raw,
        settings.map {
            LibraryOptions(it.mediaFilters, it.sortOption, it.sortOrder, it.pinnedAlbums, it.albumsSortBy, it.albumsSortReversed)
        }.distinctUntilChanged(),
        randomSeed,
    ) { items, o, seed ->
        if (items == null) return@combine LibraryState(isLoading = true)
        val filtered = if (o.filters.isEmpty()) items
        else items.filter { item -> o.filters.any { it.matches(item) } }
        LibraryState(
            isLoading = false,
            all = items,
            visible = traced("library sort") { sort(filtered, o.sortOption, o.sortOrder, seed) },
            albums = traced("library albums") { media.buildAlbums(items, o.pinned, o.albumsSortBy, o.albumsSortReversed) },
        )
    }
        // Sorting ~10k items must never run on the main thread.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryState())

    private var started = false

    /** Call once storage permission is granted. Reloads on every MediaStore change. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            // The first load runs at once; only later MediaStore bursts are debounced.
            media.changes().withIndex().debounce { if (it.index == 0) 0L else 300L }.collect { reload() }
        }
    }

    suspend fun reload() {
        raw.value = media.loadAll()
    }

    fun loadTrash() = viewModelScope.launch { _trash.value = media.loadAll(trashed = true) }

    fun item(id: Long): MediaItem? = library.value.all.firstOrNull { it.id == id }

    fun albumItems(relativePath: String, order: SortOrder): List<MediaItem> {
        val byAdded = settings.value.sortOption == SortOption.DATE_ADDED
        return library.value.all.filter { it.relativePath == relativePath }
            .let { list -> if (order == SortOrder.ASCENDING) list.sortedBy { it.sortDate(byAdded) } else list.sortedByDescending { it.sortDate(byAdded) } }
    }

    fun favorites(): List<MediaItem> {
        val ids = settings.value.favoriteIds
        return library.value.all.filter { it.id in ids }
    }

    /** List the photo viewer pages through for [MediaSource.Custom] (search results, categories). */
    var customList: List<MediaItem> = emptyList()

    /** The file another app last opened with this one. */
    var externalItem by mutableStateOf<MediaItem?>(null)
        private set

    /** Where to open [externalItem]: its folder when MediaStore knows it, else just the file. */
    var externalOpen by mutableStateOf<ExternalOpen?>(null)
        private set

    fun openExternal(item: MediaItem, uri: android.net.Uri) {
        viewModelScope.launch {
            val location = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { locateInMediaStore(getApplication<Application>().contentResolver, uri) }.getOrNull()
            }
            externalItem = item
            externalOpen = ExternalOpen(item, location)
        }
    }

    /** A folder's items, ordered the way file managers offer: names compare numbers by value. */
    fun folderItems(relativePath: String, sortBy: FolderSortBy, reversed: Boolean): List<MediaItem> {
        val order: Comparator<MediaItem> = when (sortBy) {
            FolderSortBy.NAME -> naturalNameOrder
            // Newest and largest first, as file managers default to.
            FolderSortBy.DATE -> compareByDescending<MediaItem> { it.dateModified }.then(naturalNameOrder)
            FolderSortBy.SIZE -> compareByDescending<MediaItem> { it.size }.then(naturalNameOrder)
            FolderSortBy.TYPE -> compareBy<MediaItem> { it.displayName.substringAfterLast('.', "").lowercase() }.then(naturalNameOrder)
        }
        return library.value.all.filter { it.relativePath == relativePath }.sortedWith(if (reversed) order.reversed() else order)
    }

    fun reshuffle() {
        randomSeed.value = Random.nextLong()
    }

    // Each returns a consent PendingIntent to launch, or null when finished already.
    fun trashRequest(items: Collection<MediaItem>): PendingIntent? = media.trashRequest(items)
    fun restoreRequest(items: Collection<MediaItem>): PendingIntent? = media.trashRequest(items, trash = false)
    fun deleteRequest(items: Collection<MediaItem>): PendingIntent? = media.deleteRequest(items)
    fun writeRequest(items: Collection<MediaItem>): PendingIntent? = media.writeRequest(items)
    suspend fun rename(item: MediaItem, newName: String) = media.rename(item, newName)

    /**
     * Like the original createPerfectGridListItemsWithSortOrder: days are ordered by date
     * (newest or oldest first), and [option] only reorders items inside each day. The date is
     * [MediaItem.dateTaken] everywhere (sorting, day headers, date search), not DATE_ADDED:
     * a photo copied to the phone in 2023 but taken in 2021 belongs to 2021.
     * The exception is [SortOption.DATE_ADDED], which uses the date the file arrived on the
     * phone for both, so a fresh Lightroom export (which keeps the original capture date) is on top.
     */
    private fun sort(items: List<MediaItem>, option: SortOption, order: SortOrder, seed: Long): List<MediaItem> {
        val byAdded = option == SortOption.DATE_ADDED
        val byDate = if (order == SortOrder.ASCENDING) items.sortedBy { it.sortDate(byAdded) } else items.sortedByDescending { it.sortDate(byAdded) }
        if (option == SortOption.DEFAULT || byAdded) return byDate
        val random = Random(seed)
        val tz = java.util.TimeZone.getDefault()
        val dayKey = { item: MediaItem -> Math.floorDiv(item.dateTaken + tz.getOffset(item.dateTaken), DAY_MS) }
        return byDate.groupBy(dayKey).values.flatMap { day ->
            when (option) {
                SortOption.NAME -> day.sortedBy { it.displayName.lowercase() }
                SortOption.SIZE -> day.sortedByDescending { it.size }
                SortOption.DATE_MODIFIED -> day.sortedByDescending { it.dateModified }
                SortOption.RANDOM -> day.shuffled(random)
                SortOption.DEFAULT, SortOption.DATE_ADDED -> day
            }
        }
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
