package com.example.galleryakio.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.galleryakio.data.MediaItem
import com.example.galleryakio.data.normalizeForSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

data class SearchResults(
    val query: String = "",
    /** File-name and folder-name matches. */
    val byName: List<MediaItem> = emptyList(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel : ViewModel() {
    val query = MutableStateFlow("")
    private val library = MutableStateFlow<List<MediaItem>>(emptyList())

    /** Called with the full library whenever it changes. */
    fun onLibrary(items: List<MediaItem>) {
        library.value = items
    }

    val results: StateFlow<SearchResults> = combine(
        query.map { it.trim() }.distinctUntilChanged().debounce(250),
        library,
    ) { q, items -> q to items }
        .mapLatest { (q, items) ->
            if (q.isEmpty()) return@mapLatest SearchResults()
            withContext(Dispatchers.Default) {
                // Every word must appear in the file name (extension included) or the folder name.
                val words = normalizeForSearch(q).split(Regex("\\s+"))
                val byName = items.filter { item ->
                    val haystack = normalizeForSearch("${item.displayName} ${item.bucketName}")
                    words.all { it in haystack }
                }
                SearchResults(q, byName)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResults())
}
