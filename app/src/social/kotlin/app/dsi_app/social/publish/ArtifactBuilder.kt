package app.dsi_app.social.publish

import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.VCard
import app.dsi_app.core.dsi.publish.Artifact
import app.dsi_app.core.dsi.publish.BuildPost
import app.dsi_app.core.dsi.publish.DesiredFile
import app.dsi_app.core.dsi.publish.FeedBuilder
import app.dsi_app.core.dsi.publish.FeedSigner
import app.dsi_app.core.dsi.publish.Opml
import app.dsi_app.core.dsi.publish.PostContent
import app.dsi_app.core.dsi.publish.PostFile
import app.dsi_app.core.dsi.publish.PublishOptions
import app.dsi_app.core.dsi.publish.SiteInfo
import app.dsi_app.core.dsi.UrlNormalizer

/** A published post as stored in the account folder. [id] is stable (the file's short id) and becomes the feed `guid`. */
data class PostItem(val id: String, val localPath: String, val content: PostContent)

/** A contact card the user chose to share, as the raw file text. */
data class SharedCard(val path: String, val text: String)

class BuildInput(
    val options: PublishOptions,
    val site: SiteInfo,
    /** Published posts only (drafts never leave the device). */
    val posts: List<PostItem>,
    val publicUrl: (String) -> String,
    val imageBytes: (String) -> ByteArray?,
    val meVcf: String?,
    val shared: List<SharedCard>,
    val signer: FeedSigner?,
    val crypto: Ed25519,
    val renderMarkdown: (String) -> String,
)

/** A signature made during this build; the caller writes it back into the post file so a rebuild reuses it. */
data class SignatureUpdate(val postId: String, val signatureHex: String, val keyId: String)

class BuildOutput(val files: List<DesiredFile>, val signatures: List<SignatureUpdate>, val warnings: List<String>)

/**
 * Turns the account's files into what one connection should hold. Only the artifacts the connection's [PublishOptions] accept are
 * produced: a product built on the device is returned as its result, one built on the host as its raw inputs.
 */
object ArtifactBuilder {
    fun build(i: BuildInput): BuildOutput {
        val files = ArrayList<DesiredFile>()
        val sigs = ArrayList<SignatureUpdate>()
        val warnings = ArrayList<String>()
        val accepted = i.options.accepted()
        val me = i.meVcf?.let { runCatching { DsiCard.parse(it) }.getOrNull() }

        if (Artifact.FEED in accepted) {
            val posts = i.posts.map { p ->
                val html = if (p.content.useHtml) p.content.body else i.renderMarkdown(p.content.body)
                BuildPost(
                    p.id, p.content.title, p.content.dateIso, html, link = i.site.link.ifBlank { null },
                    imageUrl = p.content.image?.let { img -> if (img.startsWith("http")) img else i.publicUrl(img) }, signatureHex = p.content.signature, keyId = p.content.keyId,
                )
            }
            val finished = if (i.options.signing == PublishOptions.Signing.DEVICE) posts.map { bp ->
                if (me != null && FeedBuilder.hasValidSignature(bp, me, i.crypto)) bp
                else if (i.signer != null && me?.keys?.any { it.b64 == i.signer.keyId } == true) {
                    FeedBuilder.sign(bp, i.signer).also { sigs += SignatureUpdate(bp.id, it.signatureHex!!, it.keyId!!) }
                } else {
                    warnings += "unsigned:${bp.id}"
                    bp.copy(signatureHex = null, keyId = null)
                }
            } else posts.map { it.copy(signatureHex = null, keyId = null) }
            files += DesiredFile("feeds.rss", FeedBuilder.build(i.site, finished).toByteArray(), Artifact.FEED)
        }

        if (Artifact.SOURCES in accepted) {
            val used = HashSet<String>()
            for (p in i.posts) {
                var path = PostFile.path(p.content.dateIso, p.content.title)
                if (!used.add(path)) { path = path.removeSuffix(".md") + "-${p.id}.md"; used.add(path) }
                // The host needs an absolute image address; local-only fields never leave the device.
                val sent = p.content.copy(image = p.content.image?.let { img -> if (img.startsWith("http")) img else i.publicUrl(img) }, signature = null, keyId = null, draft = false)
                files += DesiredFile(path, PostFile.render(sent).toByteArray(), Artifact.SOURCES)
            }
        }

        if (Artifact.ASSETS in accepted) {
            for (img in i.posts.mapNotNull { it.content.image }.filter { !it.startsWith("http") }.distinct()) {
                val bytes = i.imageBytes(img)
                if (bytes != null) files += DesiredFile(img, bytes, Artifact.ASSETS) else warnings += "missing-image:$img"
            }
        }

        if (Artifact.PROFILE in accepted && i.meVcf != null) files += DesiredFile("me.vcf", i.meVcf.toByteArray(), Artifact.PROFILE)

        val cards = i.shared.mapNotNull { s -> runCatching { VCard.parse(s.text) }.getOrNull()?.let { s to it } }
        if (Artifact.CONNECTIONS in accepted && cards.isNotEmpty()) {
            files += DesiredFile("connections.vcf", cards.joinToString("") { it.second.serialize() }.toByteArray(), Artifact.CONNECTIONS)
        }
        if (Artifact.FOLLOWING in accepted) {
            val outlines = Opml.outlinesOf(cards.map { DsiCard(it.second) })
            if (outlines.isNotEmpty()) files += DesiredFile("following.opml", Opml.build(i.site.title.ifBlank { "Following" }, outlines).toByteArray(), Artifact.FOLLOWING)
        }
        if (Artifact.SHARED_CARDS in accepted) {
            for ((s, card) in cards) {
                val slug = DsiCard(card).source?.let(UrlNormalizer::slug) ?: s.path.substringAfterLast('/').removeSuffix(".vcf")
                files += DesiredFile("sources/connections/$slug.vcf", s.text.toByteArray(), Artifact.SHARED_CARDS)
            }
        }
        return BuildOutput(files, sigs, warnings)
    }
}
