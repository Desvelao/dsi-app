package app.dsi_app.social.publish

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import app.dsi_app.R
import app.dsi_app.plugin.DsiPlugin
import app.dsi_app.plugin.NavEntry
import app.dsi_app.plugin.ProfileSection
import app.dsi_app.ui.components.DsiIcons
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import app.dsi_app.ui.theme.Dsi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Social flavor: "My feed" (drafts, post editor, provider connections). */
class PublishPlugin @Inject constructor() : DsiPlugin {
    override val id = "publish"

    override fun NavGraphBuilder.routes(nav: NavHostController) {
        composable(PublishRoutes.MY_FEED) { MyFeedScreen(nav) }
        composable(PublishRoutes.EDITOR, arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L })) { e: NavBackStackEntry ->
            PostEditorScreen(nav, e.arguments?.getLong("id")?.takeIf { it >= 0 })
        }
        composable(PublishRoutes.SETUP) { ProviderSetupScreen(nav) }
    }

    override fun navEntries() = listOf(NavEntry(PublishRoutes.MY_FEED, R.string.nav_my_feed, DsiIcons.Edit, order = 30))

    /** "Share in my connections": opt in, per contact, to appearing in the published connections and following list. */
    override fun profileSections() = listOf(ProfileSection("share") { _, path -> ShareSection(path) })
}

/** The scheduled refresh also syncs publishing, so edits (profile, shared contacts, signatures) reach the receivers without a tap. */
class PublishSyncHook @Inject constructor(private val outbox: OutboxService) : app.dsi_app.work.RefreshHook {
    override suspend fun afterContactsRefreshed(account: app.dsi_app.accounts.Account): List<app.dsi_app.notify.AppNotice> {
        runCatching { outbox.run(account) }
        return emptyList()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PublishModule {
    @Binds @IntoSet abstract fun plugin(p: PublishPlugin): DsiPlugin
    @Binds @IntoSet abstract fun syncHook(h: PublishSyncHook): app.dsi_app.work.RefreshHook
}

@Composable
private fun ShareSection(path: String) {
    // Only contacts can be shared; the account's own identity card is published as the profile instead.
    if (path.startsWith("me/")) return
    val vm: PublishViewModel = hiltViewModel()
    val c = Dsi.colors
    var shared by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) { shared = withContext(Dispatchers.IO) { vm.isShared(path) } }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(shared, role = Role.Switch) { shared = it; vm.setShared(path, it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.share_in_connections), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Switch(shared, null)
        }
        Text(stringResource(R.string.share_in_connections_hint), color = c.textSecondary, fontSize = 13.sp)
    }
}
