package com.island.phone.ai.prompt.check

import com.island.phone.ai.context.ContextReadResult
import com.island.phone.ai.prompt.OrderedPrompt
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.WorldbookMountEntity

// 体检查出来的问题分哪几种（P3-4 的九项检查，一项一种）
enum class CheckKind {
    // 同一块资料被读了好几次，或者两块内容一模一样
    DUPLICATE_BLOCK,

    // 该有的资料没读到
    MISSING_DATA,

    // 读到了别的角色的东西
    CROSS_CHARACTER,

    // 工具类任务（比如记忆总结）挂了前、中、后的世界书
    ILLEGAL_MOUNT,

    // 输出格式没有放在最后
    FORMAT_NOT_LAST,

    // 最高世界书不在第一位
    HIGHEST_NOT_FIRST,

    // 条目开着，正文却是空的
    EMPTY_ENABLED,

    // 拼完以后还留着没换掉的变量
    UNEXPANDED_VARIABLE,

    // 挂着的世界书里有条目的位置在某个位置，但这个位置对应的预设条目被关掉了（或这套预设里没有）
    MOUNT_SLOT_OFF,
}

// 一条问题。itemId、stableCode 指向相关的预设条目，和条目无关的问题留空。
// 只有「世界书挂载不合法」会在发送前拦住，其余只是提醒，不拦、也不会暗中改顺序
class CheckIssue(
    val kind: CheckKind,
    val itemId: Long?,
    val stableCode: String?,
    val detail: String,
) {
    val blocksSend: Boolean get() = kind == CheckKind.ILLEGAL_MOUNT
}

// 体检要看的东西：这个场景当前用的条目、共用读取的结果、拼好的结果，以及本次的场景、任务、角色和挂载。
// characterIds 是本次允许出现的角色（私聊一个，群聊是所有成员）；mounts 传这个场景的挂载记录，不相干的会被自动忽略。
// entrySlots 是挂着的世界书里、开着的条目各自所在的位置（位置是条目自己的设置）；没传（空）时，位置就看挂载记录里写的
// （挂载记录里的位置现在统一是最高，这是老调用方式的兜底）
class PromptCheckInput(
    val items: List<PresetItemEntity>,
    val read: ContextReadResult,
    val prompt: OrderedPrompt,
    val scene: String,
    val taskKey: String?,
    val characterIds: Set<Long>,
    val groupId: Long? = null,
    val mounts: List<WorldbookMountEntity> = emptyList(),
    val entrySlots: List<Int> = emptyList(),
)

class PromptCheckReport(val issues: List<CheckIssue>) {
    // 会拦住发送的
    val blocking: List<CheckIssue> get() = issues.filter { it.blocksSend }

    // 只提醒的
    val warnings: List<CheckIssue> get() = issues.filter { !it.blocksSend }

    val canSend: Boolean get() = blocking.isEmpty()

    fun of(kind: CheckKind): List<CheckIssue> = issues.filter { it.kind == kind }
}
