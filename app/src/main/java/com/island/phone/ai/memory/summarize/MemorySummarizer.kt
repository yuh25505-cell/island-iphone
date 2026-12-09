package com.island.phone.ai.memory.summarize

import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextReader
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SourceRange
import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.input.MemoryIntake
import com.island.phone.ai.memory.input.MemoryIntakeResult
import com.island.phone.ai.memory.input.MemoryRejectReason
import com.island.phone.ai.parse.FailReason
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.ai.parse.MemorySummaryKind
import com.island.phone.ai.parse.MemorySummaryParser
import com.island.phone.ai.parse.NameBook
import com.island.phone.ai.prompt.OrderedPromptAssembler
import com.island.phone.ai.prompt.PromptContext
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.PresetRepository
import com.island.phone.net.ApiConfig
import com.island.phone.net.ChatMessage
import com.island.phone.net.ChatRequest
import com.island.phone.net.ChatRole
import com.island.phone.net.GuardedResult
import com.island.phone.net.OutputStructures
import com.island.phone.net.ReplyGuard
import com.island.phone.net.RequestRecord

// 一次总结的结果
sealed interface SummarizeResult {
    // 校验通过的候选，已经放进任务队列（taskId），等写入那一步来取；这里不碰记忆表
    class Candidates(
        val items: List<MemoryCandidate>,
        val taskId: Long,
        val record: RequestRecord,
    ) : SummarizeResult

    // 模型写了空的 items：这一段没有值得记的。不留任务
    class NothingToRemember(val record: RequestRecord) : SummarizeResult

    // 提交时就被拒收（番外小剧场、关了记忆、没有新内容、范围不对）。原因已记在任务队列里
    class Rejected(val reason: MemoryRejectReason, val detail: String) : SummarizeResult

    // 没成功。taskId 不为空表示已进重试队列，原始回复（如果有）留在任务里，一条记忆都没写
    class Failed(val message: String, val reason: FailReason?, val taskId: Long?) : SummarizeResult
}

// 总结调用（P6-2）：用「记忆总结工具」预设里对应的那一组条目，走共用读取和新拼装器，调用记忆总结接口，
// 回复交给解析层校验。校验通过的当作候选放进任务队列，不直接写记忆表；救不回的把原始回复和原因留在任务里，进重试队列。
// 水位在这里不动：只有后面整个写入事务成功才推进（P6-6）。
// 现在只能总结「记在角色名下的聊天」：相遇、梦境、群聊的原文读取各自接入时再接上
class MemorySummarizer(
    private val db: IslandDatabase,
    private val presets: PresetRepository,
    private val reader: ContextReader,
    private val guard: ReplyGuard,
    private val apiConfig: suspend () -> ApiConfig?,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val aux get() = db.memoryAuxDao()

    // userPersonaId 为空就用正在使用的我的人设。retryTaskId 是重试时原来那条任务的编号
    suspend fun summarize(
        input: MemoryInput,
        userPersonaId: Long? = null,
        retryTaskId: Long? = null,
    ): SummarizeResult {
        val lastId = aux.watermarkOf(input.sourceKey)?.lastRecordId ?: 0L
        when (val checked = MemoryIntake.check(input, lastId)) {
            is MemoryIntakeResult.Rejected -> {
                logRejected(input, checked.detail)
                return SummarizeResult.Rejected(checked.reason, checked.detail)
            }
            is MemoryIntakeResult.Accepted -> Unit
        }

        val kind = kindOf(input.taskKey)
            ?: return SummarizeResult.Failed("不认识的总结任务：" + input.taskKey, null, null)
        if (input.ownerScope != MemoryOwnerScope.CHARACTER) {
            return SummarizeResult.Failed("现在只能总结记在角色名下的内容", null, null)
        }
        val config = apiConfig()
            ?: return SummarizeResult.Failed("还没有设置记忆总结用的接口", null, null)

        val character = db.characterDao().byId(input.ownerId)
            ?: return SummarizeResult.Failed("找不到这个角色", null, null)
        val persona = if (userPersonaId == null) db.personaDao().current() else db.personaDao().byId(userPersonaId)
        val bundle = presets.presetFor(PresetScene.MEMORY_SUMMARY)
            ?: return SummarizeResult.Failed("还没有记忆总结预设", null, null)

        val manual = input.manualText
        val request = ContextReadRequest(
            appId = input.sourceApp,
            sceneId = ContextScenes.MEMORY_SUMMARY,
            taskType = input.taskKey,
            characterId = character.id,
            userPersonaId = persona?.id,
            presetId = bundle.profile.id,
            includeRecentContext = manual == null,
            sourceRange = if (manual == null) {
                SourceRange(
                    startTime = input.startTime,
                    endTime = input.endTime,
                    startRecordId = input.fromRecordId,
                    endRecordId = input.toRecordId,
                )
            } else {
                null
            },
        )
        val read = reader.read(request)
        if (manual == null && read.usable.none { it.kind == ContextBlockKind.RECENT_CONTEXT }) {
            return SummarizeResult.Failed("这一段原文现在读不到", null, null)
        }

        val userName = persona?.name.orEmpty()
        val prompt = OrderedPromptAssembler.assemble(
            items = bundle.items,
            result = read,
            taskKey = input.summaryGroup,
            context = PromptContext(charName = character.name, userName = userName),
            turnInput = manual.orEmpty(),
        )
        if (prompt.items.isEmpty()) {
            return SummarizeResult.Failed("这一组总结的条目都没有拼进提示词", null, null)
        }
        // 这个角色自己填的总结补充没有预设条目接它，接在最后
        val supplements = prompt.unplaced
            .filter { it.kind == ContextBlockKind.SUMMARY_SUPPLEMENT }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
        val text = (listOf(prompt.text) + supplements).joinToString("\n\n")

        val ids = LinkedHashMap<String, String>()
        ids[character.name] = "char:" + character.id
        if (persona != null && userName.isNotBlank()) ids[userName] = "persona:" + persona.id
        val names = NameBook.ofIds(ids)

        var lastRaw = ""
        val outcome = guard.generate(
            config,
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, text)),
                structure = OutputStructures.MEMORY_ITEMS,
            ),
        ) { raw ->
            lastRaw = raw
            MemorySummaryParser.parse(raw, kind, names)
        }

        return when (outcome) {
            is GuardedResult.Success -> {
                if (retryTaskId != null) aux.deleteTask(retryTaskId)
                if (outcome.value.isEmpty()) {
                    SummarizeResult.NothingToRemember(outcome.record)
                } else {
                    val taskId = aux.insertTask(
                        task(MemoryTaskPayload.forCandidates(input, outcome.value, outcome.record.rescued), MemoryTaskStatus.PENDING),
                    )
                    SummarizeResult.Candidates(outcome.value, taskId, outcome.record)
                }
            }
            is GuardedResult.Failed -> {
                val taskId = queueRetry(input, persona?.id, outcome.reason, outcome.message, lastRaw, retryTaskId)
                SummarizeResult.Failed(outcome.message, outcome.reason, taskId)
            }
        }
    }

    // 队列里一条等重试的总结任务：用任务里存的输入再来一次
    suspend fun retryTask(taskId: Long): SummarizeResult? {
        val task = aux.taskById(taskId) ?: return null
        if (MemoryTaskPayload.stageOf(task.payload) != MemoryTaskPayload.STAGE_SUMMARIZE) return null
        val (input, personaId) = MemoryTaskPayload.readRetry(task.payload) ?: return null
        return summarize(input, personaId, taskId)
    }

    private fun kindOf(taskKey: String): MemorySummaryKind? = when (taskKey) {
        "chat_summary" -> MemorySummaryKind.CHAT
        "encounter_summary" -> MemorySummaryKind.MEET
        "dream_summary" -> MemorySummaryKind.DREAM
        else -> null
    }

    private fun task(payload: String, status: Int): MemoryTaskEntity {
        val now = clock()
        return MemoryTaskEntity(
            taskType = MemoryTaskType.SUMMARIZE,
            payload = payload,
            status = status,
            nextRetryAt = now,
            createdAt = now,
            updatedAt = now,
        )
    }

    // 失败的总结进重试队列；原始回复和原因留着。重试间隔由以后的后台任务决定，这里不写死
    private suspend fun queueRetry(
        input: MemoryInput,
        personaId: Long?,
        reason: FailReason?,
        message: String,
        raw: String,
        retryTaskId: Long?,
    ): Long {
        val why = (reason?.name?.let { "$it：" } ?: "") + message
        val old = retryTaskId?.let { aux.taskById(it) }
        if (old != null) {
            aux.updateTask(
                old.copy(
                    status = MemoryTaskStatus.PENDING,
                    retryCount = old.retryCount + 1,
                    errorReason = why,
                    rawResponse = raw.ifEmpty { null },
                    nextRetryAt = clock(),
                    updatedAt = clock(),
                ),
            )
            return old.id
        }
        val fresh = task(MemoryTaskPayload.forRetry(input, personaId), MemoryTaskStatus.PENDING)
        return aux.insertTask(fresh.copy(errorReason = why, rawResponse = raw.ifEmpty { null }))
    }

    // 拒收也记一笔原因，不重试
    private suspend fun logRejected(input: MemoryInput, detail: String) {
        val fresh = task(MemoryTaskPayload.forRejected(input), MemoryTaskStatus.FAILED)
        aux.insertTask(fresh.copy(errorReason = detail))
    }
}
