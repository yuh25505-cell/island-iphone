package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// 表情包的小开关。跟其他设置存在同一个文件里，跟着备份走；导入备份后会跟着一起换掉
class StickerPrefsStore(private val context: Context) {

    private val recognizeOnImportKey = booleanPreferencesKey("sticker_recognize_on_import")

    // 导入时要不要把表情包全部识图，默认关
    val recognizeOnImport: Flow<Boolean> = context.settingsDataStore.data.map { it[recognizeOnImportKey] == true }

    suspend fun setRecognizeOnImport(on: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[recognizeOnImportKey] = on }
    }
}
