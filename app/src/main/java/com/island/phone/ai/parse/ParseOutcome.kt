package com.island.phone.ai.parse

// 这一次请求为什么算失败。失败交给 P2-4 的降级和重试去处理，解析层只负责说清楚原因
enum class FailReason {
    // 一个字都没有（含空数组），或者只有思考过程。空回归模型接口管，不分场景，不做专门处理
    EMPTY,

    // 整段是拒绝或道歉
    REFUSAL,

    // 认不出任何结构
    UNPARSEABLE,

    // 结构认出来了，但校验不过（比如记忆总结缺必填项）
    INVALID,

    // 中途被截断，不能只写一半
    TRUNCATED,

    // 私聊、群聊里写了已读不回，却没写内心活动（只写了一个没有内容的已读不回）。
    // TA 已读不回就必须有内心活动，这一次不能算成功，走降级和重试
    NO_THOUGHT,
}

// 解析结果：成功带结果，失败带原因。解析层所有入口都返回这个
sealed class ParseOutcome<out T> {
    // rescued：是不是靠容错才救回来的；dropped：丢掉了几项
    data class Ok<T>(
        val value: T,
        val rescued: Boolean = false,
        val dropped: Int = 0,
    ) : ParseOutcome<T>()

    data class Failed(
        val reason: FailReason,
        val detail: String = "",
    ) : ParseOutcome<Nothing>()
}
