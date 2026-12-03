package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

enum class BgFreq(val key: String, val label: String) {
    LOW("low", "偏少"),
    MID("mid", "适中"),
    HIGH("high", "偏多"),
    ;

    companion object {
        fun fromKey(key: String?): BgFreq = values().firstOrNull { it.key == key } ?: MID
    }
}

private val notifyDoneKey = booleanPreferencesKey("notify_done")
private val bgActiveKey = booleanPreferencesKey("bg_active")
private val bgFreqKey = stringPreferencesKey("bg_active_freq")
private val saveRawRepliesKey = booleanPreferencesKey("save_raw_replies")

// 系统设置里的开关。和其他设置存在同一个文件里，跟着备份走
class SystemPrefsStore(private val context: Context) {

    val notifyDone: Flow<Boolean> = context.settingsDataStore.data.map { it[notifyDoneKey] ?: true }

    val bgActive: Flow<Boolean> = context.settingsDataStore.data.map { it[bgActiveKey] ?: false }

    val bgFreq: Flow<BgFreq> = context.settingsDataStore.data.map { BgFreq.fromKey(it[bgFreqKey]) }

    val saveRawReplies: Flow<Boolean> = context.settingsDataStore.data.map { it[saveRawRepliesKey] ?: false }

    suspend fun setNotifyDone(on: Boolean) {
        context.settingsDataStore.edit { it[notifyDoneKey] = on }
    }

    suspend fun setBgActive(on: Boolean) {
        context.settingsDataStore.edit { it[bgActiveKey] = on }
    }

    suspend fun setBgFreq(freq: BgFreq) {
        context.settingsDataStore.edit { it[bgFreqKey] = freq.key }
    }

    suspend fun setSaveRawReplies(on: Boolean) {
        context.settingsDataStore.edit { it[saveRawRepliesKey] = on }
    }

    companion object {
        // 发通知前同步读一次开关，数据很小，不会卡
        fun notifyDoneEnabled(context: Context): Boolean = runBlocking {
            context.settingsDataStore.data.first()[notifyDoneKey] ?: true
        }

        // 保存回复前同步读一次开关，在后台线程里调用
        fun saveRawRepliesEnabled(context: Context): Boolean = runBlocking {
            context.settingsDataStore.data.first()[saveRawRepliesKey] ?: false
        }
    }
}
