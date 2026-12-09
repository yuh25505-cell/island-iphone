package com.island.phone.ai.memory.embed

// 向量失败后多久再试。所有数字都由用户自己填，代码里没有默认值：
// 间隔没填，失败的向量任务就留在队列里不自动重试，等用户手动点重试（按计划在屿年的向量页做）。
// baseDelayMs：第一次失败后等多久，之后每次翻倍；maxDelayMs：最长等多久，空表示不限；
// maxTries：最多试几次（第几次失败后不再试），空表示不限。
class EmbeddingRetryPolicy(
    val baseDelayMs: Long? = null,
    val maxDelayMs: Long? = null,
    val maxTries: Int? = null,
) {
    val isSet: Boolean get() = (baseDelayMs ?: 0L) > 0L

    // 第 attempt 次失败（从 1 数起）之后等多久再试；不再自动重试给空。
    // 接口自己说了要等多久（serverWaitMs）就不会比它更早
    fun delayAfter(attempt: Int, serverWaitMs: Long? = null): Long? {
        val base = baseDelayMs?.takeIf { it > 0L } ?: return null
        if (maxTries != null && attempt >= maxTries) return null
        val shift = (attempt - 1).coerceIn(0, 30)
        var delay = base.coerceAtMost(Long.MAX_VALUE shr 31) * (1L shl shift)
        if (maxDelayMs != null && maxDelayMs > 0L) delay = minOf(delay, maxDelayMs)
        if (serverWaitMs != null) delay = maxOf(delay, serverWaitMs)
        return delay
    }
}
