package app.dsi_app.accounts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.accountStore: DataStore<Preferences> by preferencesDataStore(name = "accounts")

/** Global (app-wide) list of accounts and which one is active. Everything else is per account. */
@Singleton
class AccountRegistry @Inject constructor(@ApplicationContext private val context: Context, private val ids: IdSource) {
    private val accountsKey = stringPreferencesKey("accounts")
    private val activeKey = stringPreferencesKey("active")

    val accounts: Flow<List<Account>> = context.accountStore.data.map { Account.listFromJson(it[accountsKey]) }

    val active: Flow<Account?> = context.accountStore.data.map { p ->
        val list = Account.listFromJson(p[accountsKey])
        list.firstOrNull { it.id == p[activeKey] } ?: list.firstOrNull()
    }

    suspend fun current(): Account? = active.first()

    suspend fun add(name: String, colorIndex: Int, folderUri: String): Account {
        val account = Account(ids.next(), name.trim().ifEmpty { "Account" }, colorIndex, folderUri)
        context.accountStore.edit {
            it[accountsKey] = Account.listToJson(Account.listFromJson(it[accountsKey]) + account)
            it[activeKey] = account.id
        }
        return account
    }

    suspend fun update(account: Account) = context.accountStore.edit { p ->
        p[accountsKey] = Account.listToJson(Account.listFromJson(p[accountsKey]).map { if (it.id == account.id) account else it })
    }

    suspend fun setActive(id: String) = context.accountStore.edit { it[activeKey] = id }

    suspend fun remove(id: String) = context.accountStore.edit { p ->
        val rest = Account.listFromJson(p[accountsKey]).filterNot { it.id == id }
        p[accountsKey] = Account.listToJson(rest)
        if (p[activeKey] == id) p[activeKey] = rest.firstOrNull()?.id ?: ""
    }
}
