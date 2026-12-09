package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first

// 屿年 App 记住的小选择：上次在记忆页里选的是哪个角色。
// 跟其他设置存在同一个文件里，跟着备份走；导入备份后会跟着一起换掉
class YunianPrefsStore(private val context: Context) {

    private val lastCharKey = longPreferencesKey("yunian_memory_char")

    suspend fun lastCharacter(): Long? = context.settingsDataStore.data.first()[lastCharKey]

    suspend fun setLastCharacter(id: Long) {
        context.settingsDataStore.edit { prefs -> prefs[lastCharKey] = id }
    }
}
