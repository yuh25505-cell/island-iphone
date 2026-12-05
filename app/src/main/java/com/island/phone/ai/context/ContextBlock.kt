package com.island.phone.ai.context

// 共用读取的「块」。读出来的每一样东西（角色资料、世界书、记忆、最近聊天……）都是同一种块，
// 组装器只认这一种，不用为每个 App 写一套。

// 块是什么类型。App 自己的数据（日历、朋友圈、论坛、相册等）统一用 APP_DATA，
// 靠 ContextBlock.key 区分是哪个 App 的，不为某个 App 单独加类型
enum class ContextBlockKind {
    CHARACTER,
    USER_PERSONA,
    WORLDBOOK_HIGHEST,
    WORLDBOOK_BEFORE,
    WORLDBOOK_MIDDLE,
    WORLDBOOK_AFTER,
    RECENT_CONTEXT,
    SUMMARY_MEMORY,
    VECTOR_MEMORY,
    APP_DATA,
    CURRENT_STATE,
    TIME_AND_LAST_TALK,
    INNER_DRIVE,
    PLANS_AND_REMINDERS,

    // 场景设置展开后的两样：字数整句话、这个角色的总结自定义补充
    WORD_COUNT,
    SUMMARY_SUPPLEMENT,
}

// 这块为什么没读出来
enum class SkipReason {
    // 这个场景根本用不到这块
    NOT_APPLICABLE,

    // 请求里把这块的开关关了
    SWITCHED_OFF,

    // 去读了，但里面没有内容
    EMPTY,

    // 没有权限读（没授权、封存中、不互通）
    NOT_ALLOWED,

    // 读的时候出错了
    FAILED,
}

// 记忆召回回执里的一条：这一轮这条记忆排第几、得多少分、最后用上没有、为什么
data class RecallItem(
    val memoryId: Long,
    val rank: Int,
    val score: Double,
    val selected: Boolean,
    val reason: String = "",
)

// 一次召回的回执，对应 memory_recall_receipts 表。只有记忆块带这个
data class RecallReceipt(
    val requestId: String,
    val items: List<RecallItem>,
    val createdAt: Long,
)

// 一个块。
// key：同一类型有好几块时用来区分（比如群聊里每个成员各一块角色资料、不同 App 的 App 数据），没有就留空。
// ownerCharacterId：这块内容属于哪个角色，体检用它查「有没有读到别的角色的东西」，不属于某个角色就留空。
// source：从哪读来的，给开发者页看。readAt：读的时间。
// 没读到的块，文字一定是空的，并且写明原因
data class ContextBlock(
    val kind: ContextBlockKind,
    val key: String = "",
    val text: String = "",
    val source: String = "",
    val readAt: Long = 0L,
    val ownerCharacterId: Long? = null,
    val skipReason: SkipReason? = null,
    val skipDetail: String = "",
    val receipt: RecallReceipt? = null,
) {
    // 能用的块：没被跳过，并且有内容
    val isUsable: Boolean get() = skipReason == null && text.isNotBlank()

    companion object {
        // 读到了内容。文字是空白的，就当作没读到，不会出现带标题没内容的块
        fun of(
            kind: ContextBlockKind,
            text: String,
            source: String,
            readAt: Long,
            key: String = "",
            ownerCharacterId: Long? = null,
            receipt: RecallReceipt? = null,
        ): ContextBlock {
            if (text.isBlank()) {
                return skipped(kind, SkipReason.EMPTY, source = source, readAt = readAt, key = key, ownerCharacterId = ownerCharacterId)
            }
            return ContextBlock(
                kind = kind,
                key = key,
                text = text,
                source = source,
                readAt = readAt,
                ownerCharacterId = ownerCharacterId,
                receipt = receipt,
            )
        }

        // 没读到，写明原因
        fun skipped(
            kind: ContextBlockKind,
            reason: SkipReason,
            detail: String = "",
            source: String = "",
            readAt: Long = 0L,
            key: String = "",
            ownerCharacterId: Long? = null,
        ): ContextBlock = ContextBlock(
            kind = kind,
            key = key,
            text = "",
            source = source,
            readAt = readAt,
            ownerCharacterId = ownerCharacterId,
            skipReason = reason,
            skipDetail = detail,
        )
    }
}
