package com.island.phone.ai.memory.embed

// 一次后台运行里，把到期的向量任务连着跑完：
// 一轮有进展（做完、清掉、判了失败）就接着跑下一轮；一轮里只要有「稍后重试」，
// 说明网络或接口有问题，马上停，不在出问题时反复请求；一轮什么都没做到就是没有到期的任务了
object EmbeddingDrain {
    suspend fun drain(round: suspend () -> EmbeddingRunResult): EmbeddingRunResult {
        var done = 0
        var later = 0
        var failed = 0
        var skipped = 0
        while (true) {
            val r = round()
            done += r.done
            later += r.retryLater
            failed += r.failed
            skipped += r.skipped
            val progress = r.done + r.failed + r.skipped
            if (r.retryLater > 0 || progress == 0) break
        }
        return EmbeddingRunResult(done, later, failed, skipped)
    }
}
