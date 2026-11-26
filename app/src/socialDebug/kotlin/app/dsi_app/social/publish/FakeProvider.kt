package app.dsi_app.social.publish

import app.dsi_app.R
import app.dsi_app.core.dsi.publish.ChangeSet
import app.dsi_app.core.dsi.publish.ProviderKind
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory provider for debug builds and tests: keeps the files in a map and simulates a build that finishes a few status checks
 * after each change. It lets the whole publish flow run offline.
 */
@Singleton
class FakeProvider @Inject constructor() : PublishProvider {
    override val id = "fake"
    override val kind = ProviderKind.LOCAL_FOLDER
    override val displayNameRes = R.string.provider_fake
    override val setupFields = listOf(SetupField("name", R.string.field_fake_name)) + ProviderBlocks.site(baseUrl = false) + ProviderBlocks.options(kind)

    private class Site(val files: ConcurrentHashMap<String, Pair<String, ByteArray>> = ConcurrentHashMap(), @Volatile var checksLeft: Int = 0, @Volatile var lastChange: Long = 0)

    private val sites = ConcurrentHashMap<String, Site>()
    private fun site(acc: ProviderAccount) = sites.getOrPut(acc.config["name"].orEmpty()) { Site() }
    private var counter = 0

    override suspend fun setup(input: SetupInput): Result<ProviderAccount> {
        val name = input.values["name"].orEmpty().trim()
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Name required"))
        return Result.success(ProviderAccount(0, id, "Demo · $name", ProviderBlocks.config(kind, input.values, listOf("name", "title", "description"))))
    }

    override suspend fun remote(acc: ProviderAccount): Map<String, String?> = site(acc).files.mapValues { it.value.first }

    override suspend fun apply(acc: ProviderAccount, changes: ChangeSet, known: Map<String, String?>): Result<Map<String, String?>> {
        val s = site(acc)
        val out = HashMap<String, String?>()
        for (f in changes.puts) { val v = "v${++counter}"; s.files[f.path] = v to f.bytes; out[f.path] = v }
        for (p in changes.deletes) s.files.remove(p)
        s.checksLeft = 2; s.lastChange = System.currentTimeMillis()
        return Result.success(out)
    }

    override suspend fun status(acc: ProviderAccount): PublishStatus {
        val s = site(acc)
        if (s.lastChange == 0L) return PublishStatus(BuildState.NONE)
        if (s.checksLeft > 0) { s.checksLeft--; return PublishStatus(BuildState.RUNNING) }
        return PublishStatus(BuildState.SUCCESS, buildFinishedAt = System.currentTimeMillis())
    }

    override suspend fun rebuild(acc: ProviderAccount): Result<Unit> {
        site(acc).checksLeft = 2; site(acc).lastChange = System.currentTimeMillis(); return Result.success(Unit)
    }

    override fun publicUrl(acc: ProviderAccount, path: String) = "https://demo.invalid/${acc.config["name"]}" + if (path.isEmpty()) "" else "/$path"
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FakeProviderModule {
    @Binds @IntoMap @StringKey("fake") abstract fun provider(p: FakeProvider): PublishProvider
}
