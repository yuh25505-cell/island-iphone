package com.island.phone.ai.memory.input

// 交给「记忆总结」的一份输入：哪个 App 的哪段原文、记在谁名下、要不要记。
// 每个 App 在事件结束或攒够条件时提交一份，原文留在各自的业务表里，记忆只存引用
class MemoryInput(
    // 来源 App 和场景，比如 chat、meet、dream
    val sourceApp: String,
    val scene: String,
    // 具体任务，比如 chat_summary、encounter_summary、dream_summary、dream_theater
    val taskKey: String,
    // 记在谁名下：MemoryOwnerScope 里的取值加编号
    val ownerScope: Int,
    val ownerId: Long,
    // 水位的名字：同一个来源永远用同一个，比如 chat:角色编号
    val sourceKey: String,
    // 这次要总结的原文范围：从哪条到哪条、起止时间
    val fromRecordId: Long,
    val toRecordId: Long,
    val startTime: Long,
    val endTime: Long,
    // 这个来源有没有开记忆；关了的直接拒收
    val allowMemory: Boolean = true,
    // 用「记忆总结工具」里的哪一组
    val summaryGroup: String = taskKey,
    // 里面有没有用户明确要求保留的话
    val hasUserKeep: Boolean = false,
    // 手动提交时直接带着的文字；正常来源留空，由总结时按范围去业务表里读
    val manualText: String? = null,
)

// 拒收的原因
enum class MemoryRejectReason(val label: String) {
    MEMORY_OFF("这个来源没有开记忆"),
    NOT_REMEMBERED("这类内容不写进记忆"),
    EMPTY_RANGE("没有新内容可总结"),
    BAD_RANGE("原文范围不对"),
}

// 提交的结果：收下，或者拒收并说明原因
sealed class MemoryIntakeResult {
    class Accepted(val input: MemoryInput) : MemoryIntakeResult()
    class Rejected(val reason: MemoryRejectReason, val detail: String) : MemoryIntakeResult()
}

// 提交入口的检查：只做纯判断，不碰数据库
object MemoryIntake {

    // 这些任务的内容永远不进记忆
    private val NEVER_REMEMBER = setOf("dream_theater")

    fun check(input: MemoryInput, lastRecordId: Long = 0L): MemoryIntakeResult {
        if (input.taskKey in NEVER_REMEMBER) {
            return MemoryIntakeResult.Rejected(MemoryRejectReason.NOT_REMEMBERED, MemoryRejectReason.NOT_REMEMBERED.label)
        }
        if (!input.allowMemory) {
            return MemoryIntakeResult.Rejected(MemoryRejectReason.MEMORY_OFF, MemoryRejectReason.MEMORY_OFF.label)
        }
        if (input.toRecordId < input.fromRecordId || input.endTime < input.startTime) {
            return MemoryIntakeResult.Rejected(MemoryRejectReason.BAD_RANGE, MemoryRejectReason.BAD_RANGE.label)
        }
        val manual = input.manualText
        if (manual != null) {
            if (manual.isBlank()) {
                return MemoryIntakeResult.Rejected(MemoryRejectReason.EMPTY_RANGE, MemoryRejectReason.EMPTY_RANGE.label)
            }
        } else if (input.toRecordId <= lastRecordId) {
            return MemoryIntakeResult.Rejected(MemoryRejectReason.EMPTY_RANGE, MemoryRejectReason.EMPTY_RANGE.label)
        }
        return MemoryIntakeResult.Accepted(input)
    }
}
