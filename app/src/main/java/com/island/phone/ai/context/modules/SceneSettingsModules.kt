package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SettingsOwner
import com.island.phone.ai.context.SettingsOwnerType
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.prompt.PromptVariables
import com.island.phone.ai.prompt.WordLimit
import com.island.phone.ai.prompt.WordVar

// 场景设置（字数、总结自定义补充）的来源，只按角色或群聊保存，我的人设没有。
// 这几项按角色/群聊保存的存储还没做，做好后换掉 NoSceneSettings 即可
interface SceneSettingsSource {
    suspend fun wordLimit(owner: SettingsOwner, variable: WordVar): WordLimit?

    suspend fun summarySupplement(owner: SettingsOwner, taskType: String): String
}

object NoSceneSettings : SceneSettingsSource {
    override suspend fun wordLimit(owner: SettingsOwner, variable: WordVar): WordLimit? = null

    override suspend fun summarySupplement(owner: SettingsOwner, taskType: String): String = ""
}

private fun ownerCharacter(owner: SettingsOwner): Long? =
    if (owner.type == SettingsOwnerType.CHARACTER) owner.id else null

// 字数：读「这一次的生成者」自己的字数，展开成整句话；没填就是空，整块跳过
class WordCountModule(private val source: SceneSettingsSource = NoSceneSettings) : ContextModule {
    override val kind = ContextBlockKind.WORD_COUNT

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val variable = ContextScenes.wordVarOf(request.taskType) ?: return emptyList()
        val owner = request.settingsOwner
            ?: return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "没有设置的主人", "scene_settings", env.now))
        val sentence = PromptVariables.sentence(variable, source.wordLimit(owner, variable))
        return listOf(
            ContextBlock.of(kind, sentence, "scene_settings", env.now, key = variable.id, ownerCharacterId = ownerCharacter(owner)),
        )
    }
}

// 总结自定义补充：按「角色 × 总结任务」保存，只在记忆总结这类工具任务里读
class SummarySupplementModule(private val source: SceneSettingsSource = NoSceneSettings) : ContextModule {
    override val kind = ContextBlockKind.SUMMARY_SUPPLEMENT

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val owner = request.settingsOwner
            ?: return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "没有设置的主人", "summary_prompts", env.now))
        val text = source.summarySupplement(owner, request.taskType)
        return listOf(
            ContextBlock.of(kind, text, "summary_prompts", env.now, ownerCharacterId = ownerCharacter(owner)),
        )
    }
}
