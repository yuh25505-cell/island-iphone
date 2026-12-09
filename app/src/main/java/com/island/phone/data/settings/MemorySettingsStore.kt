package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.island.phone.ai.context.SettingsOwner
import com.island.phone.ai.context.modules.MemoryRecallConfig
import com.island.phone.ai.context.modules.MemoryRecallSettings
import com.island.phone.ai.context.modules.SceneSettingsSource
import com.island.phone.ai.prompt.WordLimit
import com.island.phone.ai.prompt.WordVar
import kotlinx.coroutines.flow.first

// 记忆深度的五个数字，空就是没填
class MemoryDepthNumbers(
    val topK: Int?,
    val vectorBatch: Int?,
    val keywordCandidates: Int?,
    val expandLimit: Int?,
    val diversityHead: Int?,
)

// 屿年「记忆设置」里的设置，按角色（或群聊）各存各的：记忆深度五个数字、总结自定义补充（按「角色 × 总结任务」存）。
// 跟其他设置存在同一个文件里、跟着备份走。所有数字都由用户自己填，代码里没有默认数字；没填就是空。
// 同时当「记忆深度设置」和「总结补充来源」用：共用读取里读记忆、读总结补充都从这里取
class MemorySettingsStore(private val context: Context) : MemoryRecallSettings, SceneSettingsSource {

    private fun tag(owner: SettingsOwner) = "${owner.type.name}_${owner.id}"

    private fun numKey(name: String, owner: SettingsOwner) = intPreferencesKey("mem_set_${name}_${tag(owner)}")

    private fun suppKey(task: String, owner: SettingsOwner) = stringPreferencesKey("mem_supp_${task}_${tag(owner)}")

    suspend fun depth(owner: SettingsOwner): MemoryDepthNumbers {
        val p = context.settingsDataStore.data.first()
        return MemoryDepthNumbers(
            topK = p[numKey(TOP_K, owner)],
            vectorBatch = p[numKey(VECTOR_BATCH, owner)],
            keywordCandidates = p[numKey(KEYWORDS, owner)],
            expandLimit = p[numKey(EXPAND, owner)],
            diversityHead = p[numKey(DIVERSITY, owner)],
        )
    }

    // 传空或负数就是清掉这一项
    suspend fun setDepth(owner: SettingsOwner, numbers: MemoryDepthNumbers) {
        context.settingsDataStore.edit { p ->
            fun put(name: String, value: Int?) {
                val key = numKey(name, owner)
                if (value == null || value < 0) p.remove(key) else p[key] = value
            }
            put(TOP_K, numbers.topK)
            put(VECTOR_BATCH, numbers.vectorBatch)
            put(KEYWORDS, numbers.keywordCandidates)
            put(EXPAND, numbers.expandLimit)
            put(DIVERSITY, numbers.diversityHead)
        }
    }

    // 没填注入几条、向量一批读几条、关键词看几条中的任何一个，就是空，共用读取不读记忆；
    // “沿关联多带”和“看前几条是否单一”没填就是不启用（等于 0）
    override suspend fun config(owner: SettingsOwner): MemoryRecallConfig? {
        val d = depth(owner)
        val topK = d.topK?.takeIf { it > 0 } ?: return null
        val batch = d.vectorBatch?.takeIf { it > 0 } ?: return null
        val keywords = d.keywordCandidates?.takeIf { it > 0 } ?: return null
        return MemoryRecallConfig(topK, batch, keywords, d.expandLimit ?: 0, d.diversityHead ?: 0)
    }

    suspend fun supplement(owner: SettingsOwner, task: String): String =
        context.settingsDataStore.data.first()[suppKey(task, owner)].orEmpty()

    // 空文字就是清掉
    suspend fun setSupplement(owner: SettingsOwner, task: String, text: String) {
        context.settingsDataStore.edit { p ->
            val clean = text.trim()
            if (clean.isEmpty()) p.remove(suppKey(task, owner)) else p[suppKey(task, owner)] = clean
        }
    }

    override suspend fun summarySupplement(owner: SettingsOwner, taskType: String): String =
        supplement(owner, taskType)

    // 字数不归这里管，等字数设置做好再接
    override suspend fun wordLimit(owner: SettingsOwner, variable: WordVar): WordLimit? = null

    private companion object {
        const val TOP_K = "topk"
        const val VECTOR_BATCH = "vbatch"
        const val KEYWORDS = "kwcand"
        const val EXPAND = "expand"
        const val DIVERSITY = "diversity"
    }
}
