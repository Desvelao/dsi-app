package app.dsi_app.social.publish

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.Parser

/** Renders Markdown to styled text with Compose spans only (no WebView). Raw HTML in the source is shown as text. */
object MarkdownPreview {
    private val parser = Parser.builder().build()

    fun render(markdown: String): AnnotatedString {
        val doc = parser.parse(markdown)
        return buildAnnotatedString {
            doc.accept(object : AbstractVisitor() {
                private var ordered = 0

                override fun visit(text: Text) { append(text.literal) }
                override fun visit(n: SoftLineBreak) { append(' ') }
                override fun visit(n: HardLineBreak) { append('\n') }
                override fun visit(n: Code) { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(n.literal) } }
                override fun visit(n: Emphasis) { withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { visitChildren(n) } }
                override fun visit(n: StrongEmphasis) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { visitChildren(n) } }
                override fun visit(n: Link) { withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { visitChildren(n) } }
                override fun visit(n: Heading) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (26 - 2 * n.level.coerceAtMost(4)).sp)) { visitChildren(n) }
                    append("\n\n")
                }
                override fun visit(n: Paragraph) {
                    visitChildren(n)
                    if (n.parent !is ListItem) append("\n\n") else append('\n')
                }
                override fun visit(n: BulletList) { visitChildren(n); append('\n') }
                override fun visit(n: OrderedList) { ordered = (n.markerStartNumber ?: 1) - 1; visitChildren(n); append('\n') }
                override fun visit(n: ListItem) {
                    append(if (n.parent is OrderedList) "${++ordered}. " else "• ")
                    visitChildren(n)
                }
                override fun visit(n: FencedCodeBlock) { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(n.literal) }; append('\n') }
                override fun visit(n: IndentedCodeBlock) { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(n.literal) }; append('\n') }
            })
        }
    }
}
