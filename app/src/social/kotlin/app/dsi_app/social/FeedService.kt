package app.dsi_app.social

import app.dsi_app.accounts.Account
import app.dsi_app.accounts.IdSource
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.Ed25519
import app.dsi_app.core.dsi.Trust
import app.dsi_app.core.dsi.UrlNormalizer
import app.dsi_app.core.dsi.rss.FeedParser
import app.dsi_app.core.dsi.rss.FeedVerifier
import app.dsi_app.core.dsi.rss.XmlParseException
import app.dsi_app.data.ContactKind
import app.dsi_app.data.ContactsService
import app.dsi_app.data.DatabaseProvider
import app.dsi_app.data.FeedEntity
import app.dsi_app.data.FeedStatus
import app.dsi_app.data.PostEntity
import app.dsi_app.net.CardFetcher
import app.dsi_app.net.FetchResult
import app.dsi_app.notify.AppNotice
import app.dsi_app.work.RefreshHook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches the `X-FEED` URLs of every contact, verifies item signatures against the owning card and stores the
 * result. One failing feed only marks that feed (PLAN.md resilience rule); a signature verdict is cached in the row.
 */
@Singleton
class FeedService @Inject constructor(
    private val databases: DatabaseProvider,
    private val contacts: ContactsService,
    private val fetcher: CardFetcher,
    private val crypto: Ed25519,
    private val ids: IdSource,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : RefreshHook {
    override suspend fun afterContactsRefreshed(account: Account) = refreshAll(account)

    override suspend fun afterContactRefreshed(account: Account, path: String): List<AppNotice> {
        refreshContact(account, path)
        return emptyList()
    }

    /** Refreshes every feed; returns a notice per contact that published something new since the last time. */
    suspend fun refreshAll(a: Account): List<AppNotice> = withContext(Dispatchers.IO) {
        databases.forAccount(a).contacts().all().filter { it.kind != ContactKind.ME }.mapNotNull { row ->
            val fresh = refreshContact(a, row.fileName)
            if (fresh > 0) AppNotice("posts:${row.fileName}", context.resources.getQuantityString(app.dsi_app.R.plurals.notif_new_posts, fresh, row.fn, fresh)) else null
        }
    }

    /** Returns how many posts are new (a feed fetched for the first time reports 0 so a new follow does not spam). */
    suspend fun refreshContact(a: Account, path: String): Int = withContext(Dispatchers.IO) {
        var fresh = 0
        val card = contacts.readCard(a, path) ?: return@withContext 0
        val db = databases.forAccount(a)
        val feeds = db.feeds()
        val existing = feeds.forContact(path).associateBy { it.url }
        val wanted = card.feeds.filter { it.url.startsWith("http://") || it.url.startsWith("https://") }.distinctBy { it.url }
        existing.values.filter { e -> wanted.none { it.url == e.url } }.forEach { feeds.deletePosts(it.id); feeds.delete(it.id) }
        for (f in wanted) {
            val base = (existing[f.url] ?: FeedEntity(contactFile = path, url = f.url, language = null, tags = ""))
                .copy(language = f.language, tags = f.tags.joinToString(","))
            val inserted = feeds.upsert(base)
            fresh += fetch(a, card, base.copy(id = if (base.id != 0L) base.id else inserted))
        }
        fresh
    }

    private suspend fun fetch(a: Account, card: DsiCard, feed: FeedEntity): Int {
        val db = databases.forAccount(a)
        val now = ids.nowMillis()
        // Refuse a plain-HTTP feed for a contact whose card is served over HTTPS.
        if (card.source?.let(UrlNormalizer::isHttps) == true && !UrlNormalizer.isHttps(feed.url)) {
            db.feeds().upsert(feed.copy(status = FeedStatus.ERROR, lastError = "HTTPS required"))
            return 0
        }
        // lastFetched is the time of the last *successful* fetch (0 = never), so a failed first attempt never makes the next success report every post as new.
        var fresh = 0
        when (val r = fetcher.fetch(feed.url, feed.etag, feed.lastModified)) {
            FetchResult.NotModified -> db.feeds().upsert(feed.copy(lastFetched = now, status = FeedStatus.OK, lastError = null))
            is FetchResult.Failed -> db.feeds().upsert(feed.copy(status = FeedStatus.ERROR, lastError = r.reason))
            is FetchResult.Ok -> {
                val parsed = try {
                    FeedParser.parse(r.body)
                } catch (e: XmlParseException) {
                    db.feeds().upsert(feed.copy(status = FeedStatus.UNSUPPORTED, lastError = e.message))
                    return 0
                }
                val old = db.posts().forFeed(feed.id).associateBy { it.guid }
                val items = parsed.items.distinctBy { it.guid }.take(MAX_ITEMS)
                for (item in items) {
                    val prev = old[item.guid]
                    if (prev == null && feed.lastFetched > 0) fresh++
                    db.posts().upsert(
                        PostEntity(
                            id = prev?.id ?: 0, feedId = feed.id, guid = item.guid, pubDateRaw = item.pubDateRaw,
                            pubDate = Trust.parseDate(item.pubDateRaw)?.toEpochMilli() ?: prev?.pubDate ?: now,
                            title = item.title, description = item.descriptionPlain, link = item.link, image = item.image,
                            sigStatus = FeedVerifier.status(card, item, crypto), read = prev?.read ?: false, contentHtml = item.contentHtml,
                        ),
                    )
                }
                val keep = items.map { it.guid }.toSet()
                db.posts().delete(old.values.filter { it.guid !in keep }.map { it.id })
                db.feeds().upsert(feed.copy(etag = r.etag, lastModified = r.lastModified, lastFetched = now, status = FeedStatus.OK, lastError = null))
            }
        }
        return fresh
    }

    companion object { const val MAX_ITEMS = 50 }
}
