package app.dsi_app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dsi_app.ui.theme.AccountPalette
import app.dsi_app.ui.theme.Dsi

enum class Tone { OK, WARN, BAD, NEUTRAL }

/** Status label: text always accompanies colour so colour is never the only cue. */
@Composable
fun StatusChip(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val c = Dsi.colors
    val (bg, fg) = when (tone) {
        Tone.OK -> c.okBg to c.okFg
        Tone.WARN -> c.warnBg to c.warnFg
        Tone.BAD -> c.badBg to c.badFg
        Tone.NEUTRAL -> c.neutralBg to c.neutralFg
    }
    Box(modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 9.dp), Alignment.Center) {
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

private val avatarPairs = listOf(
    0xFFDCE8FB to 0xFF1D4E9E, 0xFFF4E1D2 to 0xFF7A3B0C, 0xFFE4DDF7 to 0xFF4B2A93, 0xFFE0EEE6 to 0xFF1E5A3A,
    0xFFF6DCE4 to 0xFF8A1F45, 0xFFDDEDF3 to 0xFF1C5468, 0xFFEEE8D8 to 0xFF5E4A12,
)

fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> (parts.first().take(1) + parts.last().take(1)).uppercase()
    }
}

@Composable
fun Avatar(name: String, size: Int = 46, modifier: Modifier = Modifier) {
    val (bg, fg) = avatarPairs[(name.hashCode() and Int.MAX_VALUE) % avatarPairs.size]
    Box(modifier.size(size.dp).clip(CircleShape).background(Color(bg)), Alignment.Center) {
        Text(initialsOf(name), color = Color(fg), fontWeight = FontWeight.Bold, fontSize = (size * 0.35f).sp)
    }
}

@Composable
fun AccountDot(letter: String, colorIndex: Int, size: Int = 32) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color(AccountPalette[colorIndex.mod(AccountPalette.size)])),
        Alignment.Center,
    ) { Text(letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size * 0.44f).sp) }
}

/** Pill at the top left of every screen: opens the account switcher. */
@Composable
fun AccountPill(name: String, letter: String, colorIndex: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Dsi.colors
    val desc = stringResource(app.dsi_app.R.string.switch_account, name)
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc }
            .padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AccountDot(letter, colorIndex)
        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(IntrinsicWidthMax))
        Icon(DsiIcons.ChevronDown, null, Modifier.size(16.dp), tint = c.textSecondary)
    }
}

private val IntrinsicWidthMax = 120.dp

/** A status message that wraps over several lines (a [StatusChip] is one line only), with an optional action below it. */
@Composable
fun NoticeBox(text: String, tone: Tone, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    val c = Dsi.colors
    val (bg, fg) = when (tone) {
        Tone.OK -> c.okBg to c.okFg
        Tone.WARN -> c.warnBg to c.warnFg
        Tone.BAD -> c.badBg to c.badFg
        Tone.NEUTRAL -> c.neutralBg to c.neutralFg
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        action?.invoke()
    }
}

@Composable
fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Icon(icon, description, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface) }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.headlineLarge, modifier = modifier)

/** Top bar of sub-screens: back or close button and a 22sp title. */
@Composable
fun SubTopBar(title: String, icon: ImageVector, iconDescription: String, actions: @Composable () -> Unit = {}, onNavigate: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(icon, iconDescription, onNavigate)
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dsi.colors.surface).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
fun PrimaryButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(if (enabled) color else Dsi.colors.border)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Text(text, color = if (enabled) Color.White else Dsi.colors.textSecondary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, danger: Boolean = false, filled: Boolean = false) {
    val c = Dsi.colors
    Box(
        modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (filled) c.text else c.surface)
            .border(BorderStroke(1.dp, if (danger) c.badFg.copy(alpha = 0.4f) else c.border), RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        Alignment.Center,
    ) { Text(text, color = if (filled) c.background else if (danger) c.badFg else c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
fun FilterPill(text: String, selected: Boolean, opensMenu: Boolean = false, onClick: () -> Unit) {
    val c = Dsi.colors
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (selected) c.text else c.surface)
            .border(1.dp, if (selected) c.text else c.border, RoundedCornerShape(24.dp))
            .clickable(role = if (opensMenu) Role.DropdownList else Role.Tab, onClick = onClick).padding(horizontal = 14.dp),
        Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, color = if (selected) c.background else c.text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, fontSize = 14.sp)
            // A pill that opens a menu says so with an arrow.
            if (opensMenu) Icon(DsiIcons.ChevronDown, null, Modifier.size(16.dp), tint = if (selected) c.background else c.textSecondary)
        }
    }
}

@Composable
fun SettingRow(label: String, value: String, onClick: () -> Unit, divider: Boolean = true) {
    val c = Dsi.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.defaultMinSize(minHeight = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(value, color = c.textSecondary, fontSize = 13.sp)
            }
            Icon(DsiIcons.ChevronRight, null, Modifier.size(18.dp), tint = c.textSecondary)
        }
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
    }
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))

/** "Hace 26 minutos" -> "hace 26 minutos": relative times are capitalised by the platform but sit mid-sentence here. */
fun CharSequence.midSentence(): String = toString().replaceFirstChar { it.lowercase() }
