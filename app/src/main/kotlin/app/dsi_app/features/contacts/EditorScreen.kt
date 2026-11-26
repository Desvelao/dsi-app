package app.dsi_app.features.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.core.dsi.DsiFeed
import app.dsi_app.core.dsi.DsiSocial
import app.dsi_app.core.dsi.EditorForm
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.SectionCard
import app.dsi_app.ui.components.SubTopBar
import app.dsi_app.ui.theme.Dsi

@Composable
fun EditorScreen(nav: NavHostController, path: String?) {
    val vm = appViewModel()
    val account by vm.active.collectAsState()
    val c = Dsi.colors
    // Saveable, so rotation, a theme or locale change and process death keep what was typed.
    var fn by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var org by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var tel by rememberSaveable { mutableStateOf("") }
    var asMe by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf("") }
    var loaded by rememberSaveable(path) { mutableStateOf(false) }
    val socials = rememberSaveable(saver = SocialListSaver) { mutableStateListOf<DsiSocial>() }
    val feeds = rememberSaveable(saver = FeedListSaver) { mutableStateListOf<DsiFeed>() }

    LaunchedEffect(path) {
        if (loaded) return@LaunchedEffect // restored after recreation: do not overwrite the user's edits
        vm.loadForm(path) { f, isMe, src ->
            fn = f.fn; title = f.title; org = f.org
            email = f.email; tel = f.tel; asMe = isMe; source = src
            socials.clear(); socials.addAll(f.socials); feeds.clear(); feeds.addAll(f.feeds)
            loaded = true
        }
    }
    val canSave = fn.isNotBlank() && (!asMe || source.startsWith("http"))
    fun save() {
        vm.saveOwn(path, EditorForm(fn, title.trim(), org.trim(), email, tel, socials.toList(), feeds.toList()), asMe, source) { saved ->
            nav.navigate(Routes.profile(saved)) { popUpTo(Routes.CONTACTS) }
        }
    }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(
            stringResource(if (path == null) R.string.new_vcard else R.string.edit_vcard), DsiIcons.Close, stringResource(R.string.cancel),
            actions = { TextButton({ save() }, enabled = canSave) { Text(stringResource(R.string.save), fontWeight = FontWeight.SemiBold) } },
            onNavigate = { nav.popBackStack() },
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field(stringResource(R.string.full_name), fn, { fn = it })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(R.string.job_title), title, { title = it }, stringResource(R.string.job_title_hint), modifier = Modifier.weight(1f))
                Field(stringResource(R.string.organization), org, { org = it }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(stringResource(R.string.email), email, { email = it }, kb = KeyboardType.Email, modifier = Modifier.weight(1f))
                Field(stringResource(R.string.phone), tel, { tel = it }, kb = KeyboardType.Phone, modifier = Modifier.weight(1f))
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.social_links), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    val addSocial = stringResource(R.string.add_social_link)
                    TextButton({ socials.add(DsiSocial("", "")) }, Modifier.semantics { contentDescription = addSocial }) { Text(stringResource(R.string.add_plus)) }
                }
                socials.forEachIndexed { i, s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(stringResource(R.string.platform), s.platform, { socials[i] = s.copy(platform = it) }, modifier = Modifier.weight(0.45f))
                        Field(stringResource(R.string.handle), s.value, { socials[i] = s.copy(value = it) }, modifier = Modifier.weight(0.55f))
                    }
                    val removeDesc = stringResource(R.string.remove_social_link, s.platform.ifBlank { "${i + 1}" })
                    TextButton({ socials.removeAt(i) }, Modifier.semantics { contentDescription = removeDesc }) { Text(stringResource(R.string.remove)) }
                }
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.feeds_xfeed), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    val addFeed = stringResource(R.string.add_feed)
                    TextButton({ feeds.add(DsiFeed("", null, emptyList())) }, Modifier.semantics { contentDescription = addFeed }) { Text(stringResource(R.string.add_plus)) }
                }
                if (feeds.isEmpty()) Text(stringResource(R.string.no_feeds_hint), color = c.textSecondary, fontSize = 13.sp)
                feeds.forEachIndexed { i, f ->
                    Field(stringResource(R.string.feed_url), f.url, { feeds[i] = f.copy(url = it) }, kb = KeyboardType.Uri)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(stringResource(R.string.language), f.language.orEmpty(), { feeds[i] = f.copy(language = it) }, modifier = Modifier.weight(0.4f))
                        Field(stringResource(R.string.tags), f.tags.joinToString(","), { feeds[i] = f.copy(tags = it.split(',').map(String::trim).filter(String::isNotEmpty)) }, modifier = Modifier.weight(0.6f))
                    }
                    val removeDesc = stringResource(R.string.remove_feed, f.url.ifBlank { "${i + 1}" })
                    TextButton({ feeds.removeAt(i) }, Modifier.semantics { contentDescription = removeDesc }) { Text(stringResource(R.string.remove)) }
                }
            }
            SectionCard {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(asMe, role = Role.Checkbox, onValueChange = { asMe = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.use_as_identity, account?.name.orEmpty()), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Checkbox(asMe, null)
                }
                Text(stringResource(R.string.use_as_identity_hint), color = c.textSecondary, fontSize = 13.sp)
                if (asMe) Field(stringResource(R.string.my_source), source, { source = it }, stringResource(R.string.my_source_hint), KeyboardType.Uri)
            }
            Text(stringResource(R.string.editor_keeps_unknown), color = c.textSecondary, fontSize = 12.sp)
        }
    }
}

private val SocialListSaver = listSaver<SnapshotStateList<DsiSocial>, List<String>>(
    save = { l -> l.map { listOf(it.platform, it.value) } },
    restore = { l -> l.map { DsiSocial(it[0], it[1]) }.toMutableStateList() },
)

private val FeedListSaver = listSaver<SnapshotStateList<DsiFeed>, List<String>>(
    // Index 1 is "" for no language (a blank language is the same as none to the card editor).
    save = { l -> l.map { listOf(it.url, it.language.orEmpty()) + it.tags } },
    restore = { l -> l.map { DsiFeed(it[0], it[1].ifEmpty { null }, it.drop(2)) }.toMutableStateList() },
)

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, hint: String = "", kb: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(10.dp),
        placeholder = if (hint.isEmpty()) null else ({ Text(hint) }), keyboardOptions = KeyboardOptions(keyboardType = kb),
    )
}
