package app.dsi_app.work

import app.dsi_app.accounts.Account
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/** Extension point run after the contacts of an account were refreshed (the Social flavor fetches feeds here). */
interface RefreshHook {
    suspend fun afterContactsRefreshed(account: Account): List<app.dsi_app.notify.AppNotice>

    /** Run after a single contact was added or refreshed, so its feeds show up without a full refresh. */
    suspend fun afterContactRefreshed(account: Account, path: String): List<app.dsi_app.notify.AppNotice> = emptyList()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RefreshHookModule {
    /** Declares the set so the Contacts flavor, which binds no hooks, still compiles. */
    @Multibinds abstract fun hooks(): Set<RefreshHook>
}
