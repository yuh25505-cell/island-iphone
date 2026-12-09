package com.island.phone.ai.memory.input

import com.island.phone.data.db.memory.MemoryAuxDao
import com.island.phone.data.db.memory.MemoryWatermarkEntity

// 每个来源已经总结到哪里。只往前走、不往回退；只有整个写入成功以后才该调 advance
class MemoryWatermarkStore(
    private val load: suspend (String) -> MemoryWatermarkEntity?,
    private val save: suspend (MemoryWatermarkEntity) -> Unit,
) {
    constructor(dao: MemoryAuxDao) : this({ dao.watermarkOf(it) }, { dao.saveWatermark(it) })

    suspend fun lastRecordId(sourceKey: String): Long = load(sourceKey)?.lastRecordId ?: 0L

    // 返回有没有真的往前推
    suspend fun advance(sourceKey: String, recordId: Long, time: Long, now: Long): Boolean {
        val old = load(sourceKey)
        if (old != null && recordId <= old.lastRecordId) return false
        save(MemoryWatermarkEntity(sourceKey, recordId, time, now))
        return true
    }
}
