package app.dsi_app.plugin

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController

/** A bottom-navigation entry contributed by a plugin. */
data class NavEntry(val route: String, val labelRes: Int, val icon: ImageVector, val order: Int)

/** Extra block shown on a contact's profile (the Social flavor adds "Recent posts" here). */
data class ProfileSection(val id: String, val content: @Composable (nav: NavHostController, contactFileName: String) -> Unit)

/** A per-account option contributed by a plugin, shown on the account settings screen. */
data class AccountSetting(val id: String, val content: @Composable (accountId: String) -> Unit)

/**
 * Compile-time plugin contract (PLAN.md, Architecture). Plugins are bound `@IntoSet` in Hilt, so the shell never
 * references a feature directly: a flavor is the set of plugins it links.
 */
interface DsiPlugin {
    val id: String
    val startRoute: String? get() = null
    fun NavGraphBuilder.routes(nav: NavHostController)
    fun navEntries(): List<NavEntry> = emptyList()
    fun profileSections(): List<ProfileSection> = emptyList()
    fun accountSettings(): List<AccountSetting> = emptyList()
}
