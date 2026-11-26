package app.dsi_app.social

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.PostRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The "Posts" block of a contact's profile: only that contact's latest posts, without the timeline's pipeline. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ContactPostsViewModel @Inject constructor(
    private val registry: AccountRegistry,
    private val databases: DatabaseProvider,
) : ViewModel() {
    fun forContact(path: String): StateFlow<List<PostRow>> = registry.active
        .flatMapLatest { a -> a?.let { databases.forAccount(it).posts().observeForContact(path, 5) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun markRead(id: Long) {
        viewModelScope.launch { registry.active.first()?.let { databases.forAccount(it).posts().markRead(id) } }
    }
}
