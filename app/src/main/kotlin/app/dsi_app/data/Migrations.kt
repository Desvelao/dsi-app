package app.dsi_app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Real migrations only (AGENTS.md): destructive migration is never used. */
object Migrations {
    /** v1 -> v2: feeds and posts of the Social flavor. */
    val V1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `feed` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `contact_file` TEXT NOT NULL, " +
                    "`url` TEXT NOT NULL, `language` TEXT, `tags` TEXT NOT NULL, `etag` TEXT, `last_modified` TEXT, " +
                    "`last_fetched` INTEGER NOT NULL, `status` TEXT NOT NULL, `last_error` TEXT)",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_contact_file_url` ON `feed` (`contact_file`, `url`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `post` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `feed_id` INTEGER NOT NULL, " +
                    "`guid` TEXT NOT NULL, `pub_date_raw` TEXT NOT NULL, `pub_date` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `link` TEXT, `image` TEXT, `sig_status` TEXT NOT NULL, `read` INTEGER NOT NULL)",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_post_feed_id_guid` ON `post` (`feed_id`, `guid`)")
        }
    }

    /** v2 -> v3: publishing connections and post drafts of the Social flavor. */
    val V2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `provider_account` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`provider_id` TEXT NOT NULL, `display_name` TEXT NOT NULL, `config_json` TEXT NOT NULL, `is_default` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `post_draft` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `provider_account_id` INTEGER, " +
                    "`remote_path` TEXT, `remote_sha` TEXT, `title` TEXT NOT NULL, `date_iso` TEXT NOT NULL, `body_md` TEXT NOT NULL, " +
                    "`image_uri` TEXT, `image_url` TEXT, `use_html` INTEGER NOT NULL, `state` TEXT NOT NULL, `queued` INTEGER NOT NULL, " +
                    "`last_error` TEXT, `updated_at` INTEGER NOT NULL, `pushed_at` INTEGER NOT NULL)",
            )
        }
    }

    /** v3 -> v4: posts become files in the account folder (`file_path`) and each connection keeps a manifest of what it was sent. */
    val V3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `post_draft` ADD COLUMN `file_path` TEXT")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `publish_state` (`connection_id` INTEGER NOT NULL, `path` TEXT NOT NULL, " +
                    "`hash` TEXT NOT NULL, `version` TEXT, PRIMARY KEY(`connection_id`, `path`))",
            )
        }
    }

    /** v4 -> v5: sanitised HTML of a post, shown on the post screen. */
    val V4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `post` ADD COLUMN `content_html` TEXT")
        }
    }

    val ALL = arrayOf(V1_2, V2_3, V3_4, V4_5)
}
