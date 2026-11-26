package app.dsi_app.social

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.core.text.HtmlCompat

/**
 * Renders the sanitised HTML of a post (see `HtmlText.sanitize` in core) with Compose spans only: no WebView, no images.
 * Links are kept as annotations and handed to [onLink], which decides whether to open them.
 */
object RichText {
    fun render(html: String, linkColor: Color, onLink: (String) -> Unit): AnnotatedString {
        val prepared = html.replace(Regex("(?i)<li>"), "<li>• ")
        val spanned = HtmlCompat.fromHtml(prepared, HtmlCompat.FROM_HTML_MODE_COMPACT)
        val text = spanned.toString().trim('\n')
        val offset = spanned.toString().length - spanned.toString().trimStart('\n').length
        return buildAnnotatedString {
            append(text)
            for (span in spanned.getSpans(0, spanned.length, Any::class.java)) {
                val start = spanned.getSpanStart(span) - offset
                val end = spanned.getSpanEnd(span) - offset
                if (start < 0 || end > text.length || start >= end) continue
                when (span) {
                    is StyleSpan -> addStyle(
                        SpanStyle(
                            fontWeight = if (span.style and Typeface.BOLD != 0) FontWeight.Bold else null,
                            fontStyle = if (span.style and Typeface.ITALIC != 0) FontStyle.Italic else null,
                        ),
                        start, end,
                    )
                    is RelativeSizeSpan -> addStyle(SpanStyle(fontSize = (16 * span.sizeChange).sp, fontWeight = FontWeight.Bold), start, end)
                    is TypefaceSpan -> if (span.family == "monospace") addStyle(SpanStyle(fontFamily = FontFamily.Monospace), start, end)
                    is UnderlineSpan -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
                    is QuoteSpan -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                    is URLSpan -> addLink(
                        LinkAnnotation.Url(
                            span.url,
                            TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                            LinkInteractionListener { (it as? LinkAnnotation.Url)?.url?.let(onLink) },
                        ),
                        start, end,
                    )
                }
            }
        }
    }
}
