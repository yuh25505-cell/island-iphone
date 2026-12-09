package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.island.phone.ai.memory.embed.EmbeddingRetryPolicy
import com.island.phone.ai.memory.embed.MigrationState
import com.island.phone.ai.memory.embed.MigrationStateStore
import kotlinx.coroutines.flow.first

// 向量化失败后怎么重试，三个数字都由用户自己填，没填就是空，不给默认数字：
// 间隔没填，失败的向量任务就不自动重试，留在队列里等手动重试。
// 跟其他设置存在同一个文件里、跟着备份走；填写的页面在屿年 App 的向量页（P8-3）。
// 这里也存「换向量模型」进行到哪了的记录（P7-4），同样跟着备份走
class EmbeddingPrefsStore(private val context: Context) : MigrationStateStore {

    private val baseKey = intPreferencesKey("embed_retry_base_minutes")
    private val maxKey = intPreferencesKey("embed_retry_max_minutes")
    private val triesKey = intPreferencesKey("embed_retry_max_tries")

    private val migrateTargetKey = stringPreferencesKey("embed_migrate_target")
    private val migrateStartedKey = longPreferencesKey("embed_migrate_started")
    private val migratePausedKey = booleanPreferencesKey("embed_migrate_paused")

    suspend fun policy(): EmbeddingRetryPolicy {
        val prefs = context.settingsDataStore.data.first()
        return EmbeddingRetryPolicy(
            baseDelayMs = prefs[baseKey]?.takeIf { it > 0 }?.let { it * MINUTE_MS },
            maxDelayMs = prefs[maxKey]?.takeIf { it > 0 }?.let { it * MINUTE_MS },
            maxTries = prefs[triesKey]?.takeIf { it > 0 },
        )
    }

    // 传 null 或小于 1 就是清掉这一项
    suspend fun set(baseMinutes: Int?, maxMinutes: Int?, maxTries: Int?) {
        context.settingsDataStore.edit { prefs ->
            put(prefs, baseKey, baseMinutes)
            put(prefs, maxKey, maxMinutes)
            put(prefs, triesKey, maxTries)
        }
    }

    override suspend fun migrationState(): MigrationState? {
        val prefs = context.settingsDataStore.data.first()
        val target = prefs[migrateTargetKey]?.takeIf { it.isNotBlank() } ?: return null
        return MigrationState(
            targetModelId = target,
            startedAt = prefs[migrateStartedKey] ?: 0L,
            paused = prefs[migratePausedKey] ?: false,
        )
    }

    override suspend fun saveMigrationState(state: MigrationState?) {
        context.settingsDataStore.edit { prefs ->
            if (state == null) {
                prefs.remove(migrateTargetKey)
                prefs.remove(migrateStartedKey)
                prefs.remove(migratePausedKey)
            } else {
                prefs[migrateTargetKey] = state.targetModelId
                prefs[migrateStartedKey] = state.startedAt
                prefs[migratePausedKey] = state.paused
            }
        }
    }

    private fun put(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        key: androidx.datastore.preferences.core.Preferences.Key<Int>,
        value: Int?,
    ) {
        if (value == null || value < 1) prefs.remove(key) else prefs[key] = value
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
