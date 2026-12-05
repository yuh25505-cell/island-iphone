package com.island.phone.ai.context

// 共用读取的「结果」：一串块，按读取的顺序排。
// 没读到的块也留在里面（带跳过原因），这样开发者页和体检能看到「为什么没有」。
// 组装器只拿 usable 的块去拼，取不到的块整块不出现，不会有空标题
data class ContextReadResult(
    val requestId: String,
    val readAt: Long,
    val blocks: List<ContextBlock>,
) {
    val usable: List<ContextBlock> get() = blocks.filter { it.isUsable }

    val skipped: List<ContextBlock> get() = blocks.filter { !it.isUsable }

    // 这一轮所有记忆块带的召回回执
    val receipts: List<RecallReceipt> get() = blocks.mapNotNull { it.receipt }

    fun ofKind(kind: ContextBlockKind): List<ContextBlock> = blocks.filter { it.kind == kind }

    fun find(kind: ContextBlockKind, key: String = ""): ContextBlock? =
        blocks.firstOrNull { it.kind == kind && it.key == key }
}
