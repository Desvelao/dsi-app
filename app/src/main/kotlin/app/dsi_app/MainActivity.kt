package app.dsi_app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import app.dsi_app.features.settings.LockScreen
import app.dsi_app.settings.AppSettings
import app.dsi_app.settings.SettingsRepository
import app.dsi_app.settings.resolveDark
import app.dsi_app.settings.resolveStart
import app.dsi_app.settings.shouldLock
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import app.dsi_app.plugin.NavEntry
import app.dsi_app.ui.theme.Dsi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import app.dsi_app.features.contacts.AppViewModel
import app.dsi_app.features.contacts.Routes
import app.dsi_app.plugin.DsiPlugin
import app.dsi_app.ui.theme.AppTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var plugins: Set<@JvmSuppressWildcards DsiPlugin>
    @Inject lateinit var settingsRepo: SettingsRepository
    private val vm: AppViewModel by viewModels()

    /** URL from a shared link or a tapped `.vcf` link; consumed once by the nav host. */
    private val pendingUrl = mutableStateOf<String?>(null)

    /** App lock: true until the user authenticates (cold start) or after the timeout in the background. */
    private val needsUnlock = mutableStateOf(true)
    private var stoppedAt: Long? = null
    private var latest = AppSettings()
    private var settingsLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent {
            // Wait for the stored settings so the first frame already has the right theme and lock state.
            val loaded by settingsRepo.settings.collectAsState(initial = null)
            val s = loaded
            if (s != null) { latest = s; settingsLoaded = true }
            val settings = s ?: AppSettings()
            val dark = resolveDark(settings.theme, isSystemInDarkTheme())
            // Bar icons follow the in-app theme, which may differ from the system one.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                )
                onDispose { }
            }
            LaunchedEffect(settings.hideInRecents) {
                if (settings.hideInRecents) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // Turning the lock on from Settings must not lock the user out of the screen they are on.
            LaunchedEffect(settings.lockEnabled) { if (!settings.lockEnabled) needsUnlock.value = false }
            AppTheme(settings) {
                // The surface fills the whole window (including behind the system bars); only content is inset.
                Surface(Modifier.fillMaxSize()) {
                    when {
                        s == null -> {}
                        settings.lockEnabled && needsUnlock.value -> LockScreen(this@MainActivity) { needsUnlock.value = false }
                        else -> Shell(settings)
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (settingsLoaded && shouldLock(latest.lockEnabled, stoppedAt, SystemClock.elapsedRealtime(), latest.lockTimeout)) needsUnlock.value = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        pendingUrl.value = when (i?.action) {
            Intent.ACTION_VIEW -> i.data?.toString()
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.startsWith("http") }
            else -> null
        }
    }

    @Composable
    private fun BottomBar(entries: List<NavEntry>, current: String?, onSelect: (String) -> Unit) {
        val c = Dsi.colors
        Row(
            Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().height(72.dp).selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            for (e in entries) {
                val selected = e.route == current
                Column(
                    Modifier.weight(1f).fillMaxHeight().selectable(selected, role = Role.Tab, onClick = { onSelect(e.route) }),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.width(56.dp).height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (selected) c.selectedPill else Color.Transparent),
                        Alignment.Center,
                    ) { Icon(e.icon, null, Modifier.size(20.dp), tint = if (selected) c.text else c.textSecondary) }
                    // The bar has a fixed height and five tabs: cap the label scale so large system text cannot make the labels touch.
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1.15f))) {
                        Text(
                            stringResource(e.labelRes), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) c.text else c.textSecondary,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Shell(settings: AppSettings) {
        val nav = rememberNavController()
        val accounts by vm.accounts.collectAsState()
        val message by vm.message.collectAsState()
        val ctx = LocalContext.current
        val list = accounts ?: return // still loading the account list
        val entries = plugins.flatMap { it.navEntries() }.sortedBy { it.order }
        // The first tab (lowest order) is the start screen: Timeline in the Social flavor, Contacts otherwise.
        val default = entries.firstOrNull()?.route ?: plugins.firstNotNullOfOrNull { it.startRoute } ?: Routes.CONTACTS
        val start = resolveStart(settings.startRoute, entries.map { it.route }, default)
        val route = nav.currentBackStackEntryAsState().value?.destination?.route
        val showBar = list.isNotEmpty() && entries.size > 1 && entries.any { it.route == route }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).then(if (showBar) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                NavHost(nav, startDestination = if (list.isEmpty()) Routes.ONBOARDING else start) {
                    for (p in plugins) with(p) { routes(nav) }
                }
            }
            if (showBar) BottomBar(entries, route) { target ->
                nav.navigate(target) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
            }
        }
        val shared = pendingUrl.value
        LaunchedEffect(shared, list.isEmpty()) {
            if (shared != null && list.isNotEmpty()) {
                vm.prefillUrl(shared); vm.fetch(); nav.navigate(Routes.ADD); pendingUrl.value = null
            }
        }
        LaunchedEffect(message) {
            message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); vm.clearMessage() }
        }
        // Account removed while on a screen: fall back to onboarding when none are left.
        LaunchedEffect(list.isEmpty()) {
            if (list.isEmpty() && nav.currentDestination?.route != Routes.ONBOARDING) nav.navigate(Routes.ONBOARDING) { popUpTo(0) }
        }
    }
}
