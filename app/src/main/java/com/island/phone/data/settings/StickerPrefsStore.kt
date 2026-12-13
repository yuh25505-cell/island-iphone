package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// 表情包和私聊输入栏的小开关。跟其他设置存在同一个文件里，跟着备份走；导入备份后会跟着一起换掉
class StickerPrefsStore(private val context: Context) {

    private val recognizeOnImportKey = booleanPreferencesKey("sticker_recognize_on_import")
    private val hideEmojiButtonKey = booleanPreferencesKey("chat_hide_emoji_button")
    private val showCountdownKey = booleanPreferencesKey("chat_show_auto_countdown")

    // 导入时要不要把表情包全部识图，默认关
    val recognizeOnImport: Flow<Boolean> = context.settingsDataStore.data.map { it[recognizeOnImportKey] == true }

    suspend fun setRecognizeOnImport(on: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[recognizeOnImportKey] = on }
    }

    // 私聊输入栏里的表情按钮要不要隐藏，默认显示；隐藏后从「＋」面板里的「表情」进
    val hideEmojiButton: Flow<Boolean> = context.settingsDataStore.data.map { it[hideEmojiButtonKey] == true }

    suspend fun setHideEmojiButton(hide: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[hideEmojiButtonKey] = hide }
    }

    // 自动回复倒计时的圆环要不要显示，默认不显示
    val showAutoCountdown: Flow<Boolean> = context.settingsDataStore.data.map { it[showCountdownKey] == true }

    suspend fun setShowAutoCountdown(show: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[showCountdownKey] = show }
    }
}
