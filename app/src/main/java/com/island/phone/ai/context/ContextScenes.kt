package com.island.phone.ai.context

import com.island.phone.ai.prompt.WordVar

// 哪个场景用哪些块，只在这一张表里定。不适用的块整块不读、不出现在结果里。
// sceneId 对应预设里的场景（chat、meet、dream、memory_summary，其余 App 用自己的名字），taskType 对应任务名。
object ContextScenes {
    const val CHAT = "chat"
    const val MEET = "meet"
    const val DREAM = "dream"
    const val MEMORY_SUMMARY = "memory_summary"

    // 记忆总结这类工具任务：世界书只开放「最高」，不读记忆、状态、时间这些
    fun isTool(sceneId: String, taskType: String): Boolean =
        sceneId == MEMORY_SUMMARY || taskType.endsWith("_summary")

    // 番外小剧场永不读记忆、聊天、相遇
    fun isTheater(taskType: String): Boolean = taskType == "dream_theater" || taskType == "theater"

    // 这个任务的内容永远不写进记忆（P6 写入管线按它拒收）。现在只有番外小剧场
    fun neverWritesMemory(taskType: String): Boolean = isTheater(taskType)

    // 最近原文从哪来：聊天读聊天，相遇读相遇历史，栖迟读梦境历史
    enum class HistorySource { CHAT, MEET, DREAM }

    fun historySource(sceneId: String, taskType: String): HistorySource = when {
        sceneId == MEET || taskType.startsWith("encounter") -> HistorySource.MEET
        sceneId == DREAM || taskType.startsWith("dream") -> HistorySource.DREAM
        else -> HistorySource.CHAT
    }

    // 这个任务用哪个字数变量，没有就是这个任务不需要字数
    fun wordVarOf(taskType: String): WordVar? = when (taskType) {
        "encounter" -> WordVar.ENCOUNTER
        "encounter_summary" -> WordVar.ENCOUNTER_SUMMARY
        "dream" -> WordVar.DREAM_ROUND
        "dream_if" -> WordVar.IF_CHAPTER
        "dream_theater" -> WordVar.THEATER
        "novel" -> WordVar.NOVEL_CHAPTER
        "couple" -> WordVar.DIARY
        else -> null
    }

    fun applies(kind: ContextBlockKind, sceneId: String, taskType: String): Boolean {
        val tool = isTool(sceneId, taskType)
        val theater = isTheater(taskType)
        return when (kind) {
            ContextBlockKind.CHARACTER,
            ContextBlockKind.USER_PERSONA,
            ContextBlockKind.WORLDBOOK_HIGHEST,
            -> true

            ContextBlockKind.WORLDBOOK_BEFORE,
            ContextBlockKind.WORLDBOOK_MIDDLE,
            ContextBlockKind.WORLDBOOK_AFTER,
            -> !tool

            ContextBlockKind.RECENT_CONTEXT ->
                tool || (!theater && (sceneId == CHAT || sceneId == MEET || sceneId == DREAM))

            ContextBlockKind.SUMMARY_MEMORY,
            ContextBlockKind.VECTOR_MEMORY,
            ContextBlockKind.APP_DATA,
            ContextBlockKind.CURRENT_STATE,
            ContextBlockKind.TIME_AND_LAST_TALK,
            ContextBlockKind.INNER_DRIVE,
            ContextBlockKind.PLANS_AND_REMINDERS,
            -> !tool && !theater

            ContextBlockKind.WORD_COUNT -> wordVarOf(taskType) != null
            ContextBlockKind.SUMMARY_SUPPLEMENT -> tool
        }
    }
}
