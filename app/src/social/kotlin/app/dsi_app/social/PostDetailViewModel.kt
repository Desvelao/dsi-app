package app.dsi_app.social

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.PostRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One post, read in full. Opening it marks it read. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PostDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val registry: AccountRegistry,
    private val databases: DatabaseProvider,
    val images: PostImageLoader,
) : ViewModel() {
    private val id: Long = savedState.get<Long>("id") ?: -1L

    val post: StateFlow<PostRow?> = registry.active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).posts().observeRow(id) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch { registry.active.first()?.let { databases.forAccount(it).posts().markRead(id) } }
    }
}
