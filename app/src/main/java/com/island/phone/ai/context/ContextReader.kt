package com.island.phone.ai.context

import com.island.phone.ai.context.modules.CharacterProfileModule
import com.island.phone.ai.context.modules.ContextData
import com.island.phone.ai.context.modules.ContextEnv
import com.island.phone.ai.context.modules.ContextModule
import com.island.phone.ai.context.modules.DbContextData
import com.island.phone.ai.context.modules.DbWorldbookSource
import com.island.phone.ai.context.modules.DriveSource
import com.island.phone.ai.context.modules.InnerDriveModule
import com.island.phone.ai.context.modules.NoDriveSource
import com.island.phone.ai.context.modules.NoSceneSettings
import com.island.phone.ai.context.modules.NoWorldbookSource
import com.island.phone.ai.context.modules.PendingModules
import com.island.phone.ai.context.modules.RecentChatModule
import com.island.phone.ai.context.modules.SceneSettingsSource
import com.island.phone.ai.context.modules.SummarySupplementModule
import com.island.phone.ai.context.modules.TimeAndLastTalkModule
import com.island.phone.ai.context.modules.UserPersonaModule
import com.island.phone.ai.context.modules.WordCountModule
import com.island.phone.ai.context.modules.WorldbookModule
import com.island.phone.ai.context.modules.WorldbookSource
import com.island.phone.data.db.IslandDatabase
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

// 共用读取的总入口：所有会让模型生成内容的地方只调它。
// 流程：逐个模块 → 不适用的场景整块不读 → 请求里开关没打开的记成「已关闭」→ 读 → 读错了只记「失败」不影响别的块 → 统一换名字。
// 读完的块按模块顺序排，没读到的块也留着（带原因），不会出现空标题的块
class ContextReader(
    private val data: ContextData,
    private val modules: List<ContextModule>,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun read(request: ContextReadRequest): ContextReadResult {
        val now = clock()
        val env = ContextEnv(data, now)
        val raw = ArrayList<ContextBlock>()
        for (module in modules) {
            if (!ContextScenes.applies(module.kind, request.sceneId, request.taskType)) continue
            if (switchedOff(module.kind, request)) {
                raw.add(ContextBlock.skipped(module.kind, SkipReason.SWITCHED_OFF, "请求里没有打开", readAt = now))
                continue
            }
            val blocks = try {
                module.read(request, env)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listOf(
                    ContextBlock.skipped(
                        module.kind,
                        SkipReason.FAILED,
                        e.message ?: e::class.java.simpleName,
                        readAt = now,
                    ),
                )
            }
            raw.addAll(blocks)
        }

        val names = HashMap<Long, String?>()
        suspend fun nameOf(id: Long?): String? {
            if (id == null) return null
            if (names.containsKey(id)) return names[id]
            val n = try {
                data.character(id)?.name
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            names[id] = n
            return n
        }
        val userName = try {
            data.persona(request.userPersonaId)?.name
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        val done = raw.map { block ->
            if (!block.isUsable) {
                block
            } else {
                val charName = nameOf(block.ownerCharacterId ?: request.characterId)
                block.copy(text = ContextTextRules.replaceNames(block.text, charName, userName))
            }
        }
        return ContextReadResult(requestId = request.requestId, readAt = now, blocks = done)
    }

    private fun switchedOff(kind: ContextBlockKind, request: ContextReadRequest): Boolean = when (kind) {
        ContextBlockKind.RECENT_CONTEXT -> !request.includeRecentContext
        ContextBlockKind.SUMMARY_MEMORY -> !request.includeSummaryMemory
        ContextBlockKind.VECTOR_MEMORY -> !request.includeVectorMemory
        ContextBlockKind.APP_DATA -> !request.includeAppData
        else -> false
    }
}

object ContextReaders {
    // 模块的默认顺序和官方预设的默认顺序一致；真正拼提示词时的顺序由预设条目的排序决定，不看这里
    fun modules(
        drive: DriveSource = NoDriveSource,
        settings: SceneSettingsSource = NoSceneSettings,
        zone: () -> ZoneId = { ZoneId.systemDefault() },
        worldbook: WorldbookSource = NoWorldbookSource,
        vectorMemory: ContextModule = PendingModules.vectorMemory,
    ): List<ContextModule> = listOf(
        WorldbookModule.highest(worldbook),
        WorldbookModule.before(worldbook),
        CharacterProfileModule(),
        UserPersonaModule(),
        PendingModules.summaryMemory,
        vectorMemory,
        WorldbookModule.middle(worldbook),
        PendingModules.currentState,
        TimeAndLastTalkModule(zone),
        InnerDriveModule(drive),
        PendingModules.appData,
        PendingModules.plans,
        WorldbookModule.after(worldbook),
        RecentChatModule(),
        WordCountModule(settings),
        SummarySupplementModule(settings),
    )

    // settings：字数、总结自定义补充的来源。不传就是不读（测试用），应用里传记忆设置的存取类
    fun standard(db: IslandDatabase, settings: SceneSettingsSource = NoSceneSettings): ContextReader =
        ContextReader(DbContextData(db), modules(settings = settings, worldbook = DbWorldbookSource(db)))
}
