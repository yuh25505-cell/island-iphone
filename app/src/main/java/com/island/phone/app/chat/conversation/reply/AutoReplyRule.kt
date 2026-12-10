package com.island.phone.app.chat.conversation.reply

/**
 * P9-1c 自动回复倒计时的判断规则。只做判断，不碰数据库和界面。
 * 等待时间由用户自己填，没填就是 null，自动回复不生效。
 */
object AutoReplyRule {
    private const val MIN_SECONDS = 5L
    private const val MAX_SECONDS = 60L * 60L

    enum class Unit { SECONDS, MINUTES }

    /** 把用户填的数字换成秒；不在 5 秒到 60 分钟之内返回 null。 */
    fun toSeconds(input: String, unit: Unit): Long? {
        val number = input.trim().toLongOrNull() ?: return null
        if (number <= 0 || number > MAX_SECONDS) return null
        val seconds = if (unit == Unit.MINUTES) number * 60 else number
        return seconds.takeIf { it in MIN_SECONDS..MAX_SECONDS }
    }

    /**
     * 我发出消息、或清空输入框后调用，返回新的到点时间（毫秒）。
     * 开关关着、没填时间、输入框里还有没发的字时返回 null（不计时）。
     */
    fun nextDueAt(enabled: Boolean, waitSeconds: Long?, draft: String, now: Long): Long? {
        if (!enabled || waitSeconds == null || draft.isNotEmpty()) return null
        return now + waitSeconds * 1000
    }

    /** 到点时是否真的触发。软件重开后已经过点的，这里同样返回 true。 */
    fun shouldFire(
        enabled: Boolean,
        dueAt: Long?,
        now: Long,
        replyRunning: Boolean,
        conversationExists: Boolean,
    ): Boolean = enabled && dueAt != null && now >= dueAt && !replyRunning && conversationExists
}
