package com.island.phone.data.preset

import com.island.phone.ai.prompt.PromptBuild
import com.island.phone.ai.prompt.SnapshotCodec
import com.island.phone.data.db.preset.PresetDao
import com.island.phone.data.db.preset.PromptSnapshotEntity
import com.island.phone.data.settings.RequestLogEntry
import com.island.phone.data.settings.RequestLogStore
import com.island.phone.net.RequestRecord

// 发送快照的写入口。只有开发者页里「保存发送内容」打开时才会写，关着就什么都不存。
// 每次请求发出前调 record，回复回来以后调 attachRecord，把档位、降档、救回、重试几次补上。
// 旧的快照由 PresetDao.saveSnapshot 自动清掉，只留最近一批
class PromptSnapshotRecorder(
    private val dao: PresetDao,
    private val log: RequestLogStore,
    private val enabled: suspend () -> Boolean,
) {

    suspend fun record(
        requestId: String,
        scene: String,
        taskKey: String,
        presetId: Long,
        characterName: String,
        build: PromptBuild,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!enabled()) return false
        dao.saveSnapshot(
            PromptSnapshotEntity(
                requestId = requestId,
                scene = scene,
                presetId = presetId,
                itemOrder = SnapshotCodec.encode(build.segments),
                finalText = build.text,
                receiptRequestId = build.receiptRequestId,
                createdAt = now,
            ),
        )
        log.add(RequestLogEntry(requestId = requestId, scene = scene, taskKey = taskKey, characterName = characterName))
        return true
    }

    suspend fun attachRecord(requestId: String, record: RequestRecord) {
        if (!enabled()) return
        log.attach(requestId, record)
    }

    // 清空所有快照和请求记录
    suspend fun clearAll() {
        dao.clearSnapshots()
        log.clear()
    }
}
