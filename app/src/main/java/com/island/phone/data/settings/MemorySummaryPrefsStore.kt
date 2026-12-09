package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.island.phone.ai.memory.input.MemorySummaryRule
import kotlinx.coroutines.flow.first

// 每个角色（或群聊）自己填的「多少条总结一次」「多久没消息就总结」。
// 各存各的，跟其他设置存在同一个文件里、跟着备份走；没填就是空，不给默认数字。
// 填写的页面在屋年 App 的记忆设置（P8-7）
class MemorySummaryPrefsStore(private val context: Context) {

    private fun countKey(ownerScope: Int, ownerId: Long) = intPreferencesKey("mem_sum_count_${ownerScope}_$ownerId")

    private fun idleKey(ownerScope: Int, ownerId: Long) = intPreferencesKey("mem_sum_idle_${ownerScope}_$ownerId")

    suspend fun get(ownerScope: Int, ownerId: Long): MemorySummaryRule {
        val prefs = context.settingsDataStore.data.first()
        return MemorySummaryRule(prefs[countKey(ownerScope, ownerId)], prefs[idleKey(ownerScope, ownerId)])
    }

    // 传 null 或小于 1 就是清掉这一项
    suspend fun set(ownerScope: Int, ownerId: Long, rule: MemorySummaryRule) {
        context.settingsDataStore.edit { prefs ->
            val c = rule.validCount
            val i = rule.validIdleMinutes
            if (c == null) prefs.remove(countKey(ownerScope, ownerId)) else prefs[countKey(ownerScope, ownerId)] = c
            if (i == null) prefs.remove(idleKey(ownerScope, ownerId)) else prefs[idleKey(ownerScope, ownerId)] = i
        }
    }
}
