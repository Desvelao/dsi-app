package app.dsi_app.social

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.accounts.Account
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.core.dsi.rss.SigStatus
import app.dsi_app.data.ContactsService
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.FeedStatus
import app.dsi_app.data.PostRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TimelineViewModel @Inject constructor(
    private val registry: AccountRegistry,
    private val databases: DatabaseProvider,
    private val contacts: ContactsService,
    private val feeds: FeedService,
) : ViewModel() {
    val active: StateFlow<Account?> = registry.active.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Posts loaded so far; "Load more" raises it (lazy loading, PLAN.md resilience rule). */
    val limit = MutableStateFlow(PAGE)
    val signedOnly = MutableStateFlow(false)
    val language = MutableStateFlow<String?>(null)
    val tag = MutableStateFlow<String?>(null)
    val refreshing = MutableStateFlow(false)
    val refreshFailed = MutableStateFlow(false)

    private val loaded: StateFlow<List<PostRow>> = combine(active, limit) { a, l -> a to l }
        .flatMapLatest { (a, l) -> a?.let { databases.forAccount(it).posts().observeTimeline(l) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val languages: StateFlow<List<String>> = loaded.combine(limit) { rows, _ -> rows.mapNotNull { it.language }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tags: StateFlow<List<String>> = loaded.combine(limit) { rows, _ ->
        rows.flatMap { it.tags.split(',') }.filter { it.isNotBlank() }.distinct().sorted()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val canLoadMore: StateFlow<Boolean> = combine(loaded, limit) { rows, l -> rows.size >= l }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val visible: StateFlow<List<PostRow>> = combine(loaded, signedOnly, language, tag) { rows, signed, lang, t ->
        rows.filter { !signed || it.post.sigStatus == SigStatus.SIGNED }
            .filter { lang == null || it.language == lang }
            .filter { t == null || it.tags.split(',').contains(t) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Unread posts in the whole timeline, not only the loaded page. */
    val unreadCount: StateFlow<Int> = active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).posts().observeUnreadCount() } ?: flowOf(0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val filtersActive: StateFlow<Boolean> = combine(signedOnly, language, tag) { s, l, t -> s || l != null || t != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // Filters apply to the loaded page: keep loading older posts while nothing in it matches.
        viewModelScope.launch {
            combine(visible, canLoadMore, filtersActive) { v, more, f -> v.isEmpty() && more && f }.collect { if (it) loadMore() }
        }
    }

    fun clearFilters() { signedOnly.value = false; language.value = null; tag.value = null }

    /** (feeds followed, feeds whose last fetch failed): tells an empty timeline apart from a broken one. */
    val feedStats: StateFlow<Pair<Int, Int>> = active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).feeds().observeAll() } ?: flowOf(emptyList()) }
        .map { all -> all.size to all.count { it.status == FeedStatus.ERROR } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0 to 0)

    fun loadMore() { limit.value += PAGE }

    /** Refreshes the cards first (a rotated key changes verdicts), then every feed. */
    fun refresh() {
        val a = active.value ?: return
        if (refreshing.value) return // the refresh icon, pull-to-refresh and the empty-state button must not overlap
        refreshing.value = true
        refreshFailed.value = false
        viewModelScope.launch {
            try {
                contacts.refreshAll(a)
                feeds.refreshAll(a)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refreshFailed.value = true
            } finally { refreshing.value = false }
        }
    }

    fun markRead(id: Long) { active.value?.let { a -> viewModelScope.launch { databases.forAccount(a).posts().markRead(id) } } }
    /** Marks everything read, or only the posts the active filters show, so a filtered view never clears unrelated posts. */
    fun markAllRead() {
        val a = active.value ?: return
        val ids = if (filtersActive.value) visible.value.map { it.post.id } else null
        viewModelScope.launch {
            val posts = databases.forAccount(a).posts()
            if (ids == null) posts.markAllRead() else ids.chunked(500).forEach { posts.markReadIds(it) }
        }
    }

    private companion object { const val PAGE = 50 }
}
