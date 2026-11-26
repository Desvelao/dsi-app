package app.dsi_app.social

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.dsi_app.core.dsi.rss.HtmlPart
import app.dsi_app.core.dsi.rss.HtmlText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import app.dsi_app.R
import app.dsi_app.core.dsi.rss.SigStatus
import app.dsi_app.ui.components.Avatar
import app.dsi_app.ui.components.DsiIcons
import app.dsi_app.ui.components.IconAction
import app.dsi_app.ui.components.PrimaryButton
import app.dsi_app.ui.theme.Dsi

/** Opens a web link in the browser. Only http(s): a feed is untrusted data and must not launch arbitrary intents. */
internal fun openLink(ctx: Context, link: String?) {
    val uri = link?.let(Uri::parse)
    if (uri != null && (uri.scheme == "https" || uri.scheme == "http")) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun PostDetailScreen(nav: NavHostController) {
    val vm: PostDetailViewModel = hiltViewModel()
    val row by vm.post.collectAsState()
    val ctx = LocalContext.current
    val c = Dsi.colors
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(DsiIcons.Back, stringResource(R.string.back)) { nav.popBackStack() }
        }
        val r = row ?: return@Column
        val p = r.post
        // The HTML is not covered by the signature, so a post whose signature failed shows only the signed plain text.
        val trusted = p.sigStatus != SigStatus.INVALID && p.sigStatus != SigStatus.REVOKED_KEY
        val html = p.contentHtml?.takeIf { trusted && it.isNotBlank() }
        val parts = remember(html, c.link) {
            html?.let { h ->
                HtmlText.parts(h).map { part ->
                    when (part) {
                        is HtmlPart.Html -> RichPart.Text(RichText.render(part.html, c.link) { url -> openLink(ctx, url) })
                        is HtmlPart.Image -> RichPart.Pic(part.url, part.alt)
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(r.contactName ?: "?", 36)
                Column(Modifier.weight(1f)) {
                    Text(r.contactName ?: r.contactFile, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    val meta = listOfNotNull(
                        DateUtils.getRelativeTimeSpanString(p.pubDate, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                        r.language, r.tags.split(',').filter { it.isNotBlank() }.joinToString(", ").ifEmpty { null },
                    ).joinToString(" · ")
                    Text(meta, color = c.textSecondary, fontSize = 12.sp)
                }
                SigChip(p.sigStatus)
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(p.title, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    when (p.sigStatus) {
                        SigStatus.INVALID -> Text(stringResource(R.string.sig_invalid_hint), color = c.badFg, fontSize = 13.sp)
                        SigStatus.REVOKED_KEY -> Text(stringResource(R.string.sig_revoked_hint), color = c.badFg, fontSize = 13.sp)
                        else -> {}
                    }
                    if (parts != null) parts.forEach { part ->
                        when (part) {
                            is RichPart.Text -> Text(part.text, fontSize = 16.sp, lineHeight = 24.sp)
                            is RichPart.Pic -> RemoteImage(vm.images, part.url, part.alt)
                        }
                    }
                    else if (p.description.isNotBlank()) Text(p.description, fontSize = 16.sp, lineHeight = 24.sp)
                }
            }
            if (!p.link.isNullOrBlank()) PrimaryButton(stringResource(R.string.post_open_link), c.link, { openLink(ctx, p.link) }, Modifier.fillMaxWidth())
        }
    }
}

private sealed interface RichPart {
    class Text(val text: androidx.compose.ui.text.AnnotatedString) : RichPart
    class Pic(val url: String, val alt: String) : RichPart
}

@Composable
private fun RemoteImage(loader: PostImageLoader, url: String, alt: String) {
    val bitmap by produceState<Bitmap?>(null, url) { value = loader.load(url) }
    val b = bitmap
    if (b != null) {
        Image(
            b.asImageBitmap(), alt.ifBlank { null }, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.FillWidth,
        )
    } else if (alt.isNotBlank()) {
        Text(alt, color = Dsi.colors.textSecondary, fontSize = 13.sp)
    }
}
