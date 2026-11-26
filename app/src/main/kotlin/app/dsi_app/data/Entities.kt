package app.dsi_app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.Embedded
import app.dsi_app.core.dsi.publish.PostState
import app.dsi_app.core.dsi.rss.SigStatus
import kotlinx.coroutines.flow.Flow

enum class ContactKind { SUBSCRIBED, OWN, ME }

enum class IdentityStatus { VERIFIED, UNVERIFIED, MISMATCH, UNREACHABLE }

/** Disposable index of one vCard file; "Rebuild index" recreates it from the folder. */
@Entity(tableName = "contact", indices = [Index("file_name", unique = true)])
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "file_name") val fileName: String,
    val kind: ContactKind,
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    val fn: String,
    val subtitle: String?,
    val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    @ColumnInfo(name = "last_checked") val lastChecked: Long = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "identity_status") val identityStatus: IdentityStatus = IdentityStatus.UNVERIFIED,
    @ColumnInfo(name = "key_changed") val keyChanged: Boolean = false,
    @ColumnInfo(name = "changed_at") val changedAt: Long = 0,
)

@Dao
interface ContactDao {
    @Query("SELECT * FROM contact ORDER BY fn COLLATE NOCASE")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contact WHERE file_name = :fileName LIMIT 1")
    fun observeByFile(fileName: String): Flow<ContactEntity?>

    @Query("SELECT * FROM contact")
    suspend fun all(): List<ContactEntity>

    @Query("SELECT * FROM contact WHERE file_name = :fileName LIMIT 1")
    suspend fun byFile(fileName: String): ContactEntity?

    @Upsert
    suspend fun upsert(c: ContactEntity)

    @Query("DELETE FROM contact WHERE file_name = :fileName")
    suspend fun delete(fileName: String)
}

enum class FeedStatus { OK, ERROR, UNSUPPORTED }

/** One `X-FEED` of a contact. Filled only by the Social flavor; the Contacts flavor leaves the table empty. */
@Entity(tableName = "feed", indices = [Index(value = ["contact_file", "url"], unique = true)])
data class FeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "contact_file") val contactFile: String,
    val url: String,
    val language: String?,
    val tags: String,
    val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    /** Time of the last successful fetch; 0 until one succeeds. */
    @ColumnInfo(name = "last_fetched") val lastFetched: Long = 0,
    val status: FeedStatus = FeedStatus.OK,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
)

@Entity(tableName = "post", indices = [Index(value = ["feed_id", "guid"], unique = true)])
data class PostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "feed_id") val feedId: Long,
    val guid: String,
    @ColumnInfo(name = "pub_date_raw") val pubDateRaw: String,
    @ColumnInfo(name = "pub_date") val pubDate: Long,
    val title: String,
    val description: String,
    val link: String?,
    val image: String?,
    @ColumnInfo(name = "sig_status") val sigStatus: SigStatus,
    val read: Boolean = false,
    /** Sanitised HTML for the post screen; display only, the signature covers [description]. */
    @ColumnInfo(name = "content_html") val contentHtml: String? = null,
)

/** A post with what the timeline needs from its feed and contact. */
data class PostRow(
    @Embedded val post: PostEntity,
    @ColumnInfo(name = "contact_file") val contactFile: String,
    @ColumnInfo(name = "contact_name") val contactName: String?,
    val language: String?,
    val tags: String,
)

@Dao
interface FeedDao {
    @Query("SELECT * FROM feed WHERE contact_file = :contactFile")
    suspend fun forContact(contactFile: String): List<FeedEntity>

    @Query("SELECT * FROM feed")
    fun observeAll(): Flow<List<FeedEntity>>

    @Upsert
    suspend fun upsert(f: FeedEntity): Long

    @Query("DELETE FROM feed WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM post WHERE feed_id = :feedId")
    suspend fun deletePosts(feedId: Long)
}

@Dao
interface PostDao {
    @Query(
        "SELECT p.*, f.contact_file AS contact_file, c.fn AS contact_name, f.language AS language, f.tags AS tags " +
            "FROM post p JOIN feed f ON p.feed_id = f.id LEFT JOIN contact c ON c.file_name = f.contact_file " +
            "ORDER BY p.pub_date DESC, p.id DESC LIMIT :limit",
    )
    fun observeTimeline(limit: Int): Flow<List<PostRow>>

    @Query(
        "SELECT p.*, f.contact_file AS contact_file, c.fn AS contact_name, f.language AS language, f.tags AS tags " +
            "FROM post p JOIN feed f ON p.feed_id = f.id LEFT JOIN contact c ON c.file_name = f.contact_file " +
            "WHERE f.contact_file = :contactFile ORDER BY p.pub_date DESC, p.id DESC LIMIT :limit",
    )
    fun observeForContact(contactFile: String, limit: Int): Flow<List<PostRow>>

    @Query(
        "SELECT p.*, f.contact_file AS contact_file, c.fn AS contact_name, f.language AS language, f.tags AS tags " +
            "FROM post p JOIN feed f ON p.feed_id = f.id LEFT JOIN contact c ON c.file_name = f.contact_file WHERE p.id = :id",
    )
    fun observeRow(id: Long): Flow<PostRow?>

    @Query("SELECT * FROM post WHERE feed_id = :feedId")
    suspend fun forFeed(feedId: Long): List<PostEntity>

    @Upsert
    suspend fun upsert(p: PostEntity)

    @Query("DELETE FROM post WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("UPDATE post SET read = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE post SET read = 1")
    suspend fun markAllRead()

    @Query("UPDATE post SET read = 1 WHERE id IN (:ids)")
    suspend fun markReadIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM post WHERE read = 0")
    fun observeUnreadCount(): Flow<Int>
}

/** A publishing connection of the account (Social flavor): which provider and its non-secret settings. */
@Entity(tableName = "provider_account")
data class ProviderAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "provider_id") val providerId: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "config_json") val configJson: String,
    @ColumnInfo(name = "is_default") val isDefault: Boolean = false,
)

/** A post the user wrote. Local until `queued`, then pushed to the provider, then published once the build is done. */
@Entity(tableName = "post_draft")
data class PostDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "provider_account_id") val providerAccountId: Long?,
    @ColumnInfo(name = "remote_path") val remotePath: String?,
    @ColumnInfo(name = "remote_sha") val remoteSha: String?,
    val title: String,
    @ColumnInfo(name = "date_iso") val dateIso: String,
    @ColumnInfo(name = "body_md") val bodyMd: String,
    @ColumnInfo(name = "image_uri") val imageUri: String?,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
    @ColumnInfo(name = "use_html") val useHtml: Boolean,
    val state: PostState,
    val queued: Boolean,
    @ColumnInfo(name = "last_error") val lastError: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "pushed_at") val pushedAt: Long,
    /** The post's Markdown file in the account folder (the source of truth); this row is a rebuildable index. */
    @ColumnInfo(name = "file_path") val filePath: String? = null,
)

/** What this app last sent to a connection for a path: lets the next sync send only what changed and spot host-side edits. */
@Entity(tableName = "publish_state", primaryKeys = ["connection_id", "path"])
data class PublishStateEntity(
    @ColumnInfo(name = "connection_id") val connectionId: Long,
    val path: String,
    val hash: String,
    val version: String?,
)

@Dao
interface PublishStateDao {
    @Query("SELECT * FROM publish_state WHERE connection_id = :connectionId")
    suspend fun forConnection(connectionId: Long): List<PublishStateEntity>

    @Upsert
    suspend fun upsert(rows: List<PublishStateEntity>)

    @Query("DELETE FROM publish_state WHERE connection_id = :connectionId AND path IN (:paths)")
    suspend fun delete(connectionId: Long, paths: List<String>)

    @Query("DELETE FROM publish_state WHERE connection_id = :connectionId")
    suspend fun clear(connectionId: Long)
}

@Dao
interface ProviderAccountDao {
    @Query("SELECT * FROM provider_account ORDER BY is_default DESC, id")
    fun observeAll(): Flow<List<ProviderAccountEntity>>

    @Query("SELECT * FROM provider_account WHERE id = :id")
    suspend fun byId(id: Long): ProviderAccountEntity?

    @Query("SELECT * FROM provider_account ORDER BY is_default DESC, id")
    suspend fun all(): List<ProviderAccountEntity>

    @Query("SELECT * FROM provider_account ORDER BY is_default DESC, id LIMIT 1")
    suspend fun defaultAccount(): ProviderAccountEntity?

    @Upsert
    suspend fun upsert(a: ProviderAccountEntity): Long

    @Query("UPDATE provider_account SET is_default = (id = :id)")
    suspend fun setDefault(id: Long)

    @Query("DELETE FROM provider_account WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PostDraftDao {
    @Query("SELECT * FROM post_draft ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<PostDraftEntity>>

    @Query("SELECT * FROM post_draft")
    suspend fun all(): List<PostDraftEntity>

    @Query("SELECT * FROM post_draft WHERE file_path = :path LIMIT 1")
    suspend fun byFile(path: String): PostDraftEntity?

    @Query("SELECT * FROM post_draft WHERE id = :id")
    suspend fun byId(id: Long): PostDraftEntity?

    @Query("SELECT * FROM post_draft WHERE state = 'DRAFT' AND queued = 1 ORDER BY updated_at")
    suspend fun queued(): List<PostDraftEntity>

    @Query("SELECT * FROM post_draft WHERE state = 'PUSHED'")
    suspend fun pushed(): List<PostDraftEntity>

    @Upsert
    suspend fun upsert(d: PostDraftEntity): Long

    /**
     * Settle a queued post as pushed, but only if it is still the row the sync started from ([expectedUpdatedAt]):
     * an edit saved during the sync keeps its queued state. Returns the number of rows changed.
     */
    @Query(
        "UPDATE post_draft SET state = 'PUSHED', queued = 0, last_error = NULL, pushed_at = :now, updated_at = :now " +
            "WHERE id = :id AND updated_at = :expectedUpdatedAt",
    )
    suspend fun settlePushed(id: Long, expectedUpdatedAt: Long, now: Long): Int

    /** Record why a queued post is still waiting, with the same unchanged-row condition as [settlePushed]. */
    @Query("UPDATE post_draft SET last_error = :error, updated_at = :now WHERE id = :id AND updated_at = :expectedUpdatedAt")
    suspend fun failQueued(id: Long, expectedUpdatedAt: Long, error: String?, now: Long): Int

    @Query("DELETE FROM post_draft WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [
        ContactEntity::class, FeedEntity::class, PostEntity::class, ProviderAccountEntity::class, PostDraftEntity::class,
        PublishStateEntity::class,
    ],
    version = 5, exportSchema = true,
)
@androidx.room.TypeConverters(Converters::class)
abstract class DsiDatabase : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun feeds(): FeedDao
    abstract fun posts(): PostDao
    abstract fun providerAccounts(): ProviderAccountDao
    abstract fun drafts(): PostDraftDao
    abstract fun publishState(): PublishStateDao
}
