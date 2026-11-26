package app.dsi_app.social

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import app.dsi_app.R
import app.dsi_app.plugin.DsiPlugin
import app.dsi_app.plugin.NavEntry
import app.dsi_app.plugin.ProfileSection
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.work.RefreshHook
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject

object SocialRoutes {
    const val TIMELINE = "timeline"
    const val POST = "post/{id}"
    fun post(id: Long) = "post/$id"
}

/** Social flavor: timeline and "Posts" on profiles. Absent from the Contacts flavor, which never compiles this file. */
class FeedsPlugin @Inject constructor() : DsiPlugin {
    override val id = "feeds"

    override fun NavGraphBuilder.routes(nav: NavHostController) {
        composable(SocialRoutes.TIMELINE) { TimelineScreen(nav) }
        composable(SocialRoutes.POST, arguments = listOf(navArgument("id") { type = NavType.LongType })) { PostDetailScreen(nav) }
    }

    override fun navEntries() = listOf(NavEntry(SocialRoutes.TIMELINE, R.string.nav_timeline, DsiIcons.Lines, order = 10))

    override fun profileSections() = listOf(ProfileSection("posts") { nav, path -> PostsSection(nav, path) })
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FeedsModule {
    @Binds @IntoSet abstract fun plugin(p: FeedsPlugin): DsiPlugin
    @Binds @IntoSet abstract fun refreshHook(s: FeedService): RefreshHook
}
