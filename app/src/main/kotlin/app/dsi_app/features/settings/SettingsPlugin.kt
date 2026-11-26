package app.dsi_app.features.settings

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import app.dsi_app.R
import app.dsi_app.plugin.DsiPlugin
import app.dsi_app.plugin.NavEntry
import app.dsi_app.ui.components.DsiIcons
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject

/** The Settings tab (language, theme, sync, security, data, About), present in both flavors. */
class SettingsPlugin @Inject constructor() : DsiPlugin {
    override val id = "settings"

    override fun navEntries() = listOf(NavEntry(ROUTE, R.string.settings, DsiIcons.Settings, order = 90))

    override fun NavGraphBuilder.routes(nav: NavHostController) {
        composable(ROUTE) { SettingsScreen() }
    }

    companion object { const val ROUTE = "settings" }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsPluginModule {
    @Binds @IntoSet abstract fun plugin(p: SettingsPlugin): DsiPlugin
}
