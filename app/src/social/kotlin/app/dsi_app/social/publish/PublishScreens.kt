package app.dsi_app.social.publish

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.core.dsi.publish.PostFile
import app.dsi_app.core.dsi.publish.PostState
import app.dsi_app.data.PostDraftEntity
import app.dsi_app.data.ProviderAccountEntity
import app.dsi_app.features.contacts.Routes
import app.dsi_app.ui.components.AccountPill
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.ErrorText
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.components.ScreenTitle
import app.dsi_app.ui.components.SecondaryButton
import app.dsi_app.ui.components.StatusChip
import app.dsi_app.ui.components.SubTopBar
import app.dsi_app.ui.components.Tone
import app.dsi_app.ui.theme.AccountPalette
import app.dsi_app.ui.theme.Dsi

object PublishRoutes {
    const val MY_FEED = "myfeed"
    const val EDITOR = "myfeed/editor?id={id}"
    const val SETUP = "myfeed/setup"
    fun editor(id: Long? = null) = if (id == null) "myfeed/editor" else "myfeed/editor?id=$id"
}

@Composable
fun MyFeedScreen(nav: NavHostController) {
    val vm: PublishViewModel = hiltViewModel()
    val account by vm.active.collectAsState()
    val conns by vm.connections.collectAsState()
    val drafts by vm.drafts.collectAsState()
    val status by vm.status.collectAsState()
    val conflicts by vm.conflicts.collectAsState()
    val outcomes by vm.outcomes.collectAsState()
    val c = Dsi.colors
    val a = account ?: return
    val accent = Color(AccountPalette[a.colorIndex.mod(AccountPalette.size)])
    val default = conns.firstOrNull()

    LaunchedEffect(a.id, drafts.count { it.state == PostState.PUSHED }) { vm.refresh() }
    val message by vm.message.collectAsState()
    val ctx = LocalContext.current
    LaunchedEffect(message) { message?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); vm.message.value = null } }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                AccountPill(a.name, a.letter, a.colorIndex, { nav.navigate(Routes.ACCOUNTS) })
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) { ScreenTitle(stringResource(R.string.my_feed_title)) }

            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (default == null) {
                    Text(stringResource(R.string.connection_none_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(stringResource(R.string.connection_none_hint), color = c.textSecondary, fontSize = 14.sp)
                    SecondaryButton(stringResource(R.string.connect_provider), { nav.navigate(PublishRoutes.SETUP) })
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c.text), Alignment.Center) {
                            Text(default.displayName.take(2).uppercase(), color = c.background, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(default.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(vm.feedUrl(default).substringAfter("://"), color = c.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton({ nav.navigate(PublishRoutes.SETUP) }) { Text(stringResource(R.string.add_provider)) }
                    }
                    // One status: when the last sync failed, the build state of the receiver says nothing useful, so it is not shown next to it.
                    val syncFailed = conns.any { outcomes[it.id]?.error != null }
                    val (txt, tone) = when (status?.build) {
                        BuildState.RUNNING -> stringResource(R.string.build_running) to Tone.WARN
                        BuildState.SUCCESS -> stringResource(R.string.build_success) to Tone.OK
                        BuildState.FAILED -> stringResource(R.string.build_failed) to Tone.BAD
                        else -> stringResource(R.string.build_none) to Tone.NEUTRAL
                    }
                    if (syncFailed) StatusChip(stringResource(R.string.sync_status_failed), Tone.BAD) else StatusChip(txt, tone)
                    // The result of the last sync of every connection: a failure is shown here instead of being silent.
                    conns.forEach { k ->
                        outcomes[k.id]?.let { o ->
                            if (o.error != null) ErrorText(o.error, c.badFg, 12.sp) { stringResource(R.string.sync_failed, k.displayName, it) }
                            else Text(
                                if (o.upToDate) stringResource(R.string.sync_up_to_date, k.displayName)
                                else stringResource(R.string.sync_ok, k.displayName, o.sent, o.deleted),
                                color = c.textSecondary, fontSize = 12.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // After a failed sync, retrying is the action that matters.
                        SecondaryButton(stringResource(R.string.sync_now), { vm.syncNow() }, filled = syncFailed)
                        if (vm.canSelfCheck()) SecondaryButton(stringResource(R.string.self_check), { vm.selfCheck() })
                        // Rebuilding is rarely needed, so it lives in a menu.
                        var moreOpen by remember { mutableStateOf(false) }
                        Box {
                            IconAction(DsiIcons.More, stringResource(R.string.more_options)) { moreOpen = true }
                            DropdownMenu(moreOpen, { moreOpen = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.rebuild)) }, { moreOpen = false; vm.rebuild() })
                            }
                        }
                    }
                }
            }
            if (conflicts.isNotEmpty()) {
                Column(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warnBg).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.conflicts_title, conflicts.size), color = c.warnFg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(stringResource(R.string.conflicts_hint), color = c.warnFg, fontSize = 13.sp)
                    conflicts.take(3).forEach { Text(it.substringAfterLast('/'), color = c.warnFg, fontSize = 12.sp) }
                }
            }

            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(drafts, key = { it.id }) { d -> DraftRow(d) { nav.navigate(PublishRoutes.editor(d.id)) } }
            }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 20.dp)
                .shadow(6.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(accent)
                .height(56.dp).clickable(role = Role.Button) { nav.navigate(PublishRoutes.editor()) }.padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(DsiIcons.Edit, null, Modifier.size(20.dp), tint = Color.White)
            Text(stringResource(R.string.new_post), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun DraftRow(d: PostDraftEntity, onClick: () -> Unit) {
    val c = Dsi.colors
    val (label, tone) = when {
        d.state == PostState.PUBLISHED -> stringResource(R.string.state_published) to Tone.OK
        d.state == PostState.PUSHED -> stringResource(R.string.state_pushed) to Tone.WARN
        d.queued -> stringResource(R.string.state_queued) to Tone.WARN
        else -> stringResource(R.string.state_draft) to Tone.NEUTRAL
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (d.pushedAt == 0L && d.state == PostState.DRAFT) stringResource(R.string.not_pushed_yet) else d.dateIso.take(10), color = c.textSecondary, fontSize = 12.sp)
            StatusChip(label, tone)
        }
        Text(d.title.ifBlank { "—" }, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // A plain-text hint of the body, so posts with similar titles can be told apart.
        val excerpt = remember(d.bodyMd) { postExcerpt(d.bodyMd) }
        if (excerpt.isNotEmpty()) Text(excerpt, color = c.textSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        d.lastError?.let { err -> ErrorText(err, c.badFg, 12.sp) { stringResource(R.string.last_error_line, it) } }
    }
}

/** Body text without the Markdown/HTML markup, on one line. */
internal fun postExcerpt(body: String): String = body
    .replace(Regex("<[^>]+>"), " ")
    .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("[#*_`>~]+"), "")
    .replace(Regex("\\s+"), " ")
    .trim()
    .take(200)

@Composable
fun PostEditorScreen(nav: NavHostController, draftId: Long?) {
    val vm: PublishViewModel = hiltViewModel()
    val conns by vm.connections.collectAsState()
    val c = Dsi.colors
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    // The body keeps its selection so formatting buttons act where the cursor is.
    var bodyField by remember { mutableStateOf(TextFieldValue("")) }
    val body = bodyField.text
    var imageUri by remember { mutableStateOf<String?>(null) }
    var baseline by remember { mutableStateOf(Triple("", "", null as String?)) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var html by remember { mutableStateOf(false) }
    var published by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(draftId == null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            imageUri = uri.toString()
        }
    }
    LaunchedEffect(draftId) {
        if (draftId != null) vm.draft(draftId)?.let { d ->
            title = d.title; bodyField = TextFieldValue(d.bodyMd); imageUri = d.imageUri; html = d.useHtml; published = d.state != PostState.DRAFT || d.pushedAt > 0
            baseline = Triple(d.title, d.bodyMd, d.imageUri); loaded = true
        }
    }
    val canPublish = loaded && title.isNotBlank() && conns.isNotEmpty()
    val dirty = loaded && Triple(title, body, imageUri) != baseline
    // Placeholder words inserted by the formatting buttons when nothing is selected.
    val boldHint = stringResource(R.string.bold).lowercase()
    val italicHint = stringResource(R.string.italic).lowercase()
    val linkHint = stringResource(R.string.format_link_text)
    // Leaving with unsaved text asks first instead of silently losing it.
    val leave = { if (dirty) confirmDiscard = true else nav.popBackStack() }
    BackHandler(enabled = dirty) { confirmDiscard = true }

    fun save(publish: Boolean) = vm.saveDraft(draftId, title, body, imageUri, html, publish) { nav.popBackStack() }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(
            stringResource(if (draftId == null) R.string.new_post else R.string.edit_post), DsiIcons.Close, stringResource(R.string.cancel),
            actions = {
                // A post that is already published stays published: editing it means publishing the new version.
                if (!published) TextButton({ save(false) }, enabled = loaded && title.isNotBlank()) { Text(stringResource(R.string.save_draft), fontWeight = FontWeight.SemiBold) }
                else if (draftId != null) TextButton({ vm.deleteDraft(draftId); nav.popBackStack() }) { Text(stringResource(R.string.delete_post)) }
            },
            onNavigate = { leave() },
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (conns.isEmpty()) stringResource(R.string.publish_no_connection) else stringResource(R.string.publish_to_all, conns.joinToString(", ") { it.displayName }),
                color = c.textSecondary, fontSize = 13.sp,
            )
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_title)) }, singleLine = true, shape = RoundedCornerShape(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabPill(stringResource(R.string.tab_write), !preview) { preview = false }
                TabPill(stringResource(R.string.tab_preview), preview) { preview = true }
            }
            if (!preview) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FormatButton("B", stringResource(R.string.bold), bold = true) { bodyField = bodyField.wrapSelection("**", "**", boldHint) }
                FormatButton("I", stringResource(R.string.italic), italic = true) { bodyField = bodyField.wrapSelection("_", "_", italicHint) }
                FormatButton("H", stringResource(R.string.format_heading)) { bodyField = bodyField.prefixLine("## ") }
                FormatButton("•", stringResource(R.string.format_list)) { bodyField = bodyField.prefixLine("- ") }
                FormatButton("“", stringResource(R.string.format_quote)) { bodyField = bodyField.prefixLine("> ") }
                FormatButton("</>", stringResource(R.string.format_code)) { bodyField = bodyField.wrapSelection("`", "`", "code") }
                FormatButton("🔗", stringResource(R.string.format_link)) { bodyField = bodyField.wrapSelection("[", "](https://)", linkHint) }
            }
            if (preview) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface).padding(14.dp)) {
                    if (body.isBlank()) Text(stringResource(R.string.preview_empty), color = c.textSecondary)
                    else Text(MarkdownPreview.render(body), fontSize = 15.sp)
                }
            } else {
                OutlinedTextField(
                    bodyField, { bodyField = it }, Modifier.fillMaxWidth().height(240.dp), shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(stringResource(R.string.body_hint)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (imageUri == null) SecondaryButton(stringResource(R.string.add_image), { pick.launch(arrayOf("image/*")) })
                else {
                    Text(stringResource(R.string.image_attached), Modifier.weight(1f), fontSize = 14.sp)
                    TextButton({ imageUri = null }) { Text(stringResource(R.string.remove_image)) }
                }
            }
            Row(Modifier.clickable(role = Role.Checkbox) { html = !html }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(html, null)
                Column(Modifier.padding(start = 8.dp)) {
                    Text(stringResource(R.string.html_content))
                    Text(stringResource(R.string.html_content_hint), color = c.textSecondary, fontSize = 12.sp)
                }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(stringResource(if (published) R.string.update_post else R.string.publish), Color(AccountPalette[0]), { save(true) }, enabled = canPublish)
            // Say why Publish is disabled instead of leaving a grey button.
            if (!canPublish && loaded) Text(stringResource(if (conns.isEmpty()) R.string.publish_needs_connection else R.string.publish_needs_title), color = c.warnFg, fontSize = 12.sp)
            Text(stringResource(R.string.publish_hint_files), color = c.textSecondary, fontSize = 12.sp)
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(stringResource(R.string.discard_changes_q)) },
        text = { Text(stringResource(R.string.discard_changes_hint)) },
        confirmButton = { TextButton({ confirmDiscard = false; nav.popBackStack() }) { Text(stringResource(R.string.discard)) } },
        dismissButton = { TextButton({ confirmDiscard = false }) { Text(stringResource(R.string.keep_editing)) } },
    )
}

/** Wraps the selection (or inserts [placeholder] when nothing is selected) between [before] and [after]. */
internal fun TextFieldValue.wrapSelection(before: String, after: String, placeholder: String): TextFieldValue {
    val sel = selection
    val chosen = if (sel.collapsed) placeholder else text.substring(sel.min, sel.max)
    val out = text.substring(0, sel.min) + before + chosen + after + text.substring(sel.max)
    val start = sel.min + before.length
    return copy(text = out, selection = TextRange(start, start + chosen.length))
}

/** Puts [prefix] at the start of the line the cursor is on. */
internal fun TextFieldValue.prefixLine(prefix: String): TextFieldValue {
    val lineStart = text.lastIndexOf('\n', (selection.min - 1).coerceAtLeast(0)).let { if (it < 0 || selection.min == 0) 0 else it + 1 }
    val out = text.substring(0, lineStart) + prefix + text.substring(lineStart)
    return copy(text = out, selection = TextRange(selection.min + prefix.length, selection.max + prefix.length))
}

@Composable
private fun FormatButton(label: String, description: String, bold: Boolean = false, italic: Boolean = false, onClick: () -> Unit) {
    val c = Dsi.colors
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp))
            .semantics { contentDescription = description }.clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) {
        Text(
            label, fontSize = 16.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Medium,
            fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
        )
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Dsi.colors
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (selected) c.selectedPill else c.surface)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 16.dp),
        Alignment.Center,
    ) { Text(text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp) }
}

/** One setup field, whatever its kind; used by the provider setup form and by the per-connection options dialog. */
@Composable
fun FieldInput(f: SetupField, values: SnapshotStateMap<String, String>) {
    val c = Dsi.colors
    val ctx = LocalContext.current
    when (f.kind) {
        FieldKind.FOLDER -> {
            val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    values[f.id] = uri.toString()
                }
            }
            SecondaryButton(stringResource(R.string.choose_folder_field), { pickFolder.launch(null) })
            if (!values[f.id].isNullOrEmpty()) Text(stringResource(R.string.folder_chosen) + ": " + android.net.Uri.parse(values[f.id]).lastPathSegment.orEmpty(), color = c.textSecondary, fontSize = 13.sp)
            f.noteRes?.let { Text(stringResource(it), color = c.textSecondary, fontSize = 13.sp) }
        }
        FieldKind.BOOL -> {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { values[f.id] = (values[f.id] != "true").toString() }, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(f.labelRes), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Switch(values[f.id] == "true", null)
            }
            f.noteRes?.let { Text(stringResource(it), color = c.warnFg, fontSize = 13.sp) }
        }
        FieldKind.CHOICE -> {
            val current = values[f.id] ?: f.choices.first().first
            Text(stringResource(f.labelRes), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            f.choices.forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { values[f.id] = value }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(current == value, null); Text(stringResource(label), Modifier.padding(start = 8.dp))
                }
            }
            f.noteRes?.let { Text(stringResource(it), color = c.textSecondary, fontSize = 13.sp) }
        }
        else -> {
            OutlinedTextField(
                values[f.id].orEmpty(), { values[f.id] = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(f.labelRes)) }, singleLine = true,
                visualTransformation = if (f.kind == FieldKind.SECRET) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (f.kind == FieldKind.SECRET) KeyboardType.Password else KeyboardType.Text),
                shape = RoundedCornerShape(10.dp),
            )
            f.noteRes?.let { Text(stringResource(it), color = c.textSecondary, fontSize = 13.sp) }
        }
    }
}

/** Provider-agnostic setup: the form is generated from the provider's [PublishProvider.setupFields]. */
@Composable
fun ProviderSetupScreen(nav: NavHostController) {
    val vm: PublishViewModel = hiltViewModel()
    val conns by vm.connections.collectAsState()
    val c = Dsi.colors
    var providerId by remember { mutableStateOf(vm.providers.firstOrNull()?.id) }
    val values = remember { mutableStateMapOf<String, String>() }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ProviderAccountEntity?>(null) }
    val provider = providerId?.let(vm::provider)
    val errorText = error?.let { stringResource(R.string.setup_failed, it) }
    val fillText = stringResource(R.string.setup_fill_required)
    // Each provider starts from the defaults of its kind (where each product is built, signing).
    LaunchedEffect(providerId) {
        values.clear()
        provider?.let { values.putAll(app.dsi_app.core.dsi.publish.PublishOptions.defaults(it.kind).toMap()) }
    }

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        SubTopBar(stringResource(R.string.setup_title), DsiIcons.Close, stringResource(R.string.cancel)) { nav.popBackStack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (conns.isNotEmpty()) {
                Text(stringResource(R.string.connections), fontWeight = FontWeight.Bold)
                conns.forEachIndexed { i, k ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(k.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (i == 0) Text(stringResource(R.string.default_connection), color = c.textSecondary, fontSize = 12.sp)
                            }
                            TextButton({ vm.removeConnection(k.id) }) { Text(stringResource(R.string.remove_connection)) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton({ editing = k }) { Text(stringResource(R.string.connection_options)) }
                            if (i != 0) TextButton({ vm.setDefault(k.id) }) { Text(stringResource(R.string.make_default)) }
                            TextButton({ vm.restoreFromFeed(k.id) }) { Text(stringResource(R.string.restore_from_feed)) }
                        }
                    }
                }
            }
            Text(stringResource(R.string.setup_pick_provider), fontWeight = FontWeight.Bold)
            vm.providers.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (p.id == providerId) c.selectedPill else c.surface)
                        .clickable(role = Role.RadioButton) { providerId = p.id }.padding(14.dp),
                ) { Text(stringResource(p.displayNameRes), fontWeight = FontWeight.SemiBold) }
            }
            provider?.setupFields?.forEach { f -> FieldInput(f, values) }
            (errorText)?.let { Text(it, color = c.badFg) }
        }
        Column(Modifier.padding(20.dp)) {
            PrimaryButton(stringResource(R.string.setup_connect), Color(AccountPalette[0]), {
                val p = provider ?: return@PrimaryButton
                if (p.setupFields.any { it.required && it.kind != FieldKind.BOOL && it.kind != FieldKind.CHOICE && values[it.id].isNullOrBlank() }) { error = fillText; return@PrimaryButton }
                vm.connect(p.id, values.toMap()) { r -> r.onSuccess { nav.popBackStack() }.onFailure { error = it.message ?: "?" } }
            }, enabled = provider != null)
        }
    }

    editing?.let { conn ->
        val kind = vm.provider(conn.providerId)?.kind
        if (kind != null) {
            val fields = remember(conn.id) { ProviderBlocks.options(kind) }
            val edit = remember(conn.id) {
                mutableStateMapOf<String, String>().apply { putAll(vm.optionsOf(conn).toMap()); }
            }
            AlertDialog(
                onDismissRequest = { editing = null },
                title = { Text(stringResource(R.string.connection_options)) },
                text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { fields.forEach { FieldInput(it, edit) } } },
                confirmButton = { TextButton({ vm.updateOptions(conn.id, edit.toMap()); editing = null }) { Text(stringResource(R.string.save)) } },
                dismissButton = { TextButton({ editing = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}
