package com.island.phone.ai.memory.write

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.summarize.MemoryTaskPayload
import org.json.JSONObject

// 一次写入的回执：这一批候选最后怎么处理的。
// 新增：新记下来的；合并：并进了已有的记忆（包括重复的，只多记一条来源）；
// 更新：已有的记忆被新状态取代；待确认：新记的里面有几条没把握；有争议：新旧互相矛盾标了争议；失败：整批没写成
class MemoryReceipt(
    val added: Int,
    val merged: Int,
    val updated: Int,
    val pending: Int,
    val disputed: Int,
    val failed: Int,
) {
    fun describe(): String =
        "新增 $added 条，合并 $merged 条，更新 $updated 条，待确认 $pending 条，有争议 $disputed 条，失败 $failed 条"

    // 写入成功后，队列里那条候选任务换成这份回执留底（任务标「完成」），正式的回执页（P8-1）从这里读
    fun toPayload(input: MemoryInput, at: Long): String =
        JSONObject()
            .put("stage", STAGE_WRITTEN)
            .put("input", MemoryTaskPayload.inputToJson(input))
            .put("at", at)
            .put(
                "receipt",
                JSONObject()
                    .put("added", added)
                    .put("merged", merged)
                    .put("updated", updated)
                    .put("pending", pending)
                    .put("disputed", disputed)
                    .put("failed", failed),
            )
            .toString()

    companion object {
        const val STAGE_WRITTEN = "written"

        fun fromPayload(payload: String): MemoryReceipt? = runCatching {
            val o = JSONObject(payload)
            if (o.optString("stage") != STAGE_WRITTEN) return@runCatching null
            val r = o.getJSONObject("receipt")
            MemoryReceipt(
                added = r.optInt("added"),
                merged = r.optInt("merged"),
                updated = r.optInt("updated"),
                pending = r.optInt("pending"),
                disputed = r.optInt("disputed"),
                failed = r.optInt("failed"),
            )
        }.getOrNull()
    }
}
