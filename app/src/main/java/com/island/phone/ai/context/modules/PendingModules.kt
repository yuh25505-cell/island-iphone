package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.SkipReason

// 还没做好的资料：先登记成空模块，读出来是写明原因的跳过块。
// 对应的功能做好后，把这里的登记换成真的读取模块，别的地方不用改
class PendingModule(override val kind: ContextBlockKind, private val detail: String) : ContextModule {
    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> =
        listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, detail, "未接入", env.now))
}

object PendingModules {
    private const val WORLDBOOK = "世界书 App 做好后接上（P5-4）"

    val worldbookHighest = PendingModule(ContextBlockKind.WORLDBOOK_HIGHEST, WORLDBOOK)
    val worldbookBefore = PendingModule(ContextBlockKind.WORLDBOOK_BEFORE, WORLDBOOK)
    val worldbookMiddle = PendingModule(ContextBlockKind.WORLDBOOK_MIDDLE, WORLDBOOK)
    val worldbookAfter = PendingModule(ContextBlockKind.WORLDBOOK_AFTER, WORLDBOOK)
    val summaryMemory = PendingModule(ContextBlockKind.SUMMARY_MEMORY, "总结记忆在记忆写入做好后接上（P6）")
    val vectorMemory = PendingModule(ContextBlockKind.VECTOR_MEMORY, "向量记忆还没接上：需要调用方把 VectorMemoryModule 传进 ContextReaders.modules（P9-1 聊天接入时接）")
    val appData = PendingModule(ContextBlockKind.APP_DATA, "各 App 接入时补上自己的读取")
    val currentState = PendingModule(ContextBlockKind.CURRENT_STATE, "日历接入后读取")
    val plans = PendingModule(ContextBlockKind.PLANS_AND_REMINDERS, "日历接入后读取")
}
