package app.dsi_app.features.identity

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

/** The Identity section, present in both flavors. */
class IdentityPlugin @Inject constructor() : DsiPlugin {
    override val id = "identity"

    override fun navEntries() = listOf(NavEntry(ROUTE, R.string.nav_identity, DsiIcons.Key, order = 40))

    override fun NavGraphBuilder.routes(nav: NavHostController) {
        composable(ROUTE) { IdentityScreen(nav) }
    }

    companion object { const val ROUTE = "identity" }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class IdentityPluginModule {
    @Binds @IntoSet abstract fun plugin(p: IdentityPlugin): DsiPlugin
}
