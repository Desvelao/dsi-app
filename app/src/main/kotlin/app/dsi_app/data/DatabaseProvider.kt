package app.dsi_app.data

import android.content.Context
import androidx.room.Room
import app.dsi_app.accounts.Account
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** One Room database file per account (`dsi-<accountId>.db`), opened lazily and cached. */
@Singleton
class DatabaseProvider @Inject constructor(@ApplicationContext private val context: Context) {
    private val open = HashMap<String, DsiDatabase>()

    @Synchronized
    fun forAccount(account: Account): DsiDatabase =
        open.getOrPut(account.id) { Room.databaseBuilder(context, DsiDatabase::class.java, account.dbName).addMigrations(*Migrations.ALL).build() }

    @Synchronized
    fun delete(account: Account) {
        open.remove(account.id)?.close()
        context.deleteDatabase(account.dbName)
    }
}
