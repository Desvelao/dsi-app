package app.dsi_app.accounts

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Source of identifiers and time, injected so tests stay deterministic (AGENTS.md). */
interface IdSource {
    fun next(): String
    fun nowMillis(): Long
}

@Singleton
class SystemIdSource @Inject constructor() : IdSource {
    override fun next(): String = UUID.randomUUID().toString().replace("-", "").take(10)
    override fun nowMillis(): Long = System.currentTimeMillis()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class IdModule {
    @Binds abstract fun ids(impl: SystemIdSource): IdSource
}
