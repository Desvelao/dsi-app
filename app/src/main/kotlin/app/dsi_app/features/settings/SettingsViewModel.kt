package app.dsi_app.features.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dsi_app.accounts.AccountRegistry
import app.dsi_app.settings.AppSettings
import app.dsi_app.settings.SettingsRepository
import app.dsi_app.work.RefreshWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SettingsRepository,
    private val registry: AccountRegistry,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repo.update(transform) }
    }

    /** Pause / Wi-Fi-only change the constraints of the periodic jobs, so every account is rescheduled. */
    fun updateSync(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repo.update(transform)
            val s = repo.current()
            registry.accounts.first().forEach { RefreshWorker.schedule(context, it, replace = true, settings = s) }
        }
    }
}
