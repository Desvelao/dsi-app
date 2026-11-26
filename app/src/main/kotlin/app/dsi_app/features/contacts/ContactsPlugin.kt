package app.dsi_app.features.contacts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import app.dsi_app.plugin.DsiPlugin
import app.dsi_app.plugin.NavEntry
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject

object Routes {
    const val ONBOARDING = "onboarding"
    const val CONTACTS = "contacts"
    const val ADD = "add"
    const val ACCOUNTS = "accounts"
    const val ONBOARDING_ADD = "onboarding/add"
    const val PROFILE = "profile/{path}"
    const val EDITOR = "editor?path={path}"
    const val ACCOUNT = "account/{id}"
    fun profile(path: String) = "profile/${android.net.Uri.encode(path)}"
    fun editor(path: String? = null) = if (path == null) "editor" else "editor?path=${android.net.Uri.encode(path)}"
    fun account(id: String) = "account/$id"
}

/** The Contacts plugin: list, profile, add from URL, editor and account screens. */
class ContactsPlugin @Inject constructor() : DsiPlugin {
    override val id = "contacts"
    override val startRoute = Routes.CONTACTS

    override fun navEntries() = listOf(NavEntry(Routes.CONTACTS, app.dsi_app.R.string.nav_contacts, app.dsi_app.ui.components.DsiIcons.People, order = 20))

    override fun NavGraphBuilder.routes(nav: NavHostController) {
        composable(Routes.CONTACTS) { ContactsScreen(nav) }
        composable(Routes.PROFILE, arguments = listOf(navArgument("path") { type = NavType.StringType })) { e: NavBackStackEntry ->
            ProfileScreen(nav, e.arguments?.getString("path").orEmpty())
        }
        composable(Routes.ADD) { AddContactScreen(nav) }
        composable(
            Routes.EDITOR, arguments = listOf(navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { e: NavBackStackEntry -> EditorScreen(nav, e.arguments?.getString("path")) }
        composable(Routes.ONBOARDING) { OnboardingScreen(nav, canCancel = false) }
        composable(Routes.ONBOARDING_ADD) { OnboardingScreen(nav, canCancel = true) }
        composable(Routes.ACCOUNTS) { SwitcherScreen(nav) }
        composable(Routes.ACCOUNT, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e: NavBackStackEntry ->
            ManageAccountScreen(nav, e.arguments?.getString("id").orEmpty())
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ContactsPluginModule {
    @Binds @IntoSet abstract fun plugin(p: ContactsPlugin): DsiPlugin
}
