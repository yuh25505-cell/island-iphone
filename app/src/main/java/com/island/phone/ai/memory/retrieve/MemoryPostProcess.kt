package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryRecallReceiptEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import java.time.Instant
import java.time.ZoneId

// 后处理要用到的数据来源，拆成接口是为了电脑上能用假数据直接测
interface PostStore {
    suspend fun linksOf(memoryId: Long): List<MemoryLinkEntity>
    suspend fun record(id: Long): MemoryRecordEntity?
}

class DbPostStore(private val db: IslandDatabase) : PostStore {
    override suspend fun linksOf(memoryId: Long): List<MemoryLinkEntity> = db.memoryDao().linksOf(memoryId)
    override suspend fun record(id: Long): MemoryRecordEntity? = db.memoryDao().recordById(id)
}

// 数量都由调用方给，这里不写默认数字。
// topK：最后注入几条；expandLimit：沿关联最多多带几条（0 就不扩展）；diversityHead：看前几条是不是太单一（0 或 1 就不管）
class PostLimits(val topK: Int, val expandLimit: Int, val diversityHead: Int)

// now：现在的时间（毫秒）；askingPast：用户这一轮是不是在问过去的事；readable：这一轮能读的记忆编号（权限过滤的结果）
class PostContext(val now: Long, val askingPast: Boolean, val readable: Set<Long>)

// 一条最终注入的记忆。marker 是给模型看的可信度标记：待确认、有争议、历史，正常的是空
class InjectedMemory(
    val record: MemoryRecordEntity,
    val rank: Int,
    val score: Double,
    val marker: String?,
    val reasons: List<String>,
)

// 一条被挡下的记忆和原因
class DroppedMemory(val record: MemoryRecordEntity, val score: Double, val reason: String)

class PostResult(val injected: List<InjectedMemory>, val dropped: List<DroppedMemory>)

// 后处理（P7-3）：对召回的候选依次做
// ①只留当前有效的版本（历史版本只在用户问过去时才留）；②沿关联多带几条相关记忆（只带这个角色自己名下、这一轮能读的）；
// ③同一件事的摘要和细节只留一个最合适的（有争议的两条都留）；④前几条不全是同一天或同一主题；⑤按注入条数截断
class MemoryPostProcess(private val store: PostStore) {

    suspend fun process(candidates: List<RecallCandidate>, ctx: PostContext, limits: PostLimits): PostResult {
        val dropped = ArrayList<DroppedMemory>()
        val pool = LinkedHashMap<Long, Item>()

        for (c in candidates) {
            val why = versionReason(c.record, ctx)
            if (why != null) {
                dropped.add(DroppedMemory(c.record, c.score, why))
                continue
            }
            pool.putIfAbsent(c.record.id, Item(c.record, c.score, c.reasons.toMutableList()))
        }
        if (limits.topK <= 0) return PostResult(emptyList(), dropped)

        expand(pool, ctx, limits)
        dedupSameEvent(pool, dropped)

        val sorted = pool.values
            .sortedWith(compareByDescending<Item> { it.score }.thenByDescending { it.record.id })
            .toMutableList()
        diversify(sorted, limits)

        val injected = ArrayList<InjectedMemory>()
        sorted.forEachIndexed { index, item ->
            if (index < limits.topK) {
                injected.add(InjectedMemory(item.record, index + 1, item.score, markerOf(item.record, ctx), item.reasons))
            } else {
                dropped.add(DroppedMemory(item.record, item.score, "排在注入条数之外"))
            }
        }
        return PostResult(injected, dropped)
    }

    private class Item(val record: MemoryRecordEntity, var score: Double, val reasons: MutableList<String>)

    // 版本：已删除、已归档永远不读；被新说法取代的和已过有效期的，只在问过去时才读
    private fun versionReason(r: MemoryRecordEntity, ctx: PostContext): String? {
        if (r.status == MemoryStatus.DELETED) return "已删除"
        if (r.status == MemoryStatus.ARCHIVED) return "已归档"
        if (ctx.askingPast) return null
        if (r.status == MemoryStatus.SUPERSEDED) return "已被新的说法取代，只在问过去时才读"
        val to = r.validTo
        if (to != null && to < ctx.now) return "已过有效期，属于过去的一段，只在问过去时才读"
        return null
    }

    private fun markerOf(r: MemoryRecordEntity, ctx: PostContext): String? {
        if (r.status == MemoryStatus.PENDING) return "待确认"
        if (r.status == MemoryStatus.DISPUTED) return "有争议"
        if (r.status == MemoryStatus.SUPERSEDED) return "历史"
        val to = r.validTo
        if (to != null && to < ctx.now) return "历史"
        return null
    }

    // 沿「后续」「兑现」关联多带几条。只带同一个归属对象名下的、这一轮能读的、当前有效的；永远不跨角色
    private suspend fun expand(pool: LinkedHashMap<Long, Item>, ctx: PostContext, limits: PostLimits) {
        if (limits.expandLimit <= 0) return
        val parents = pool.values.sortedByDescending { it.score }.toList()
        var added = 0
        for (parent in parents) {
            if (added >= limits.expandLimit) break
            for (link in store.linksOf(parent.record.id)) {
                if (added >= limits.expandLimit) break
                if (link.linkType != MemoryLinkType.FOLLOW_UP && link.linkType != MemoryLinkType.FULFILLS) continue
                val otherId = if (link.fromId == parent.record.id) link.toId else link.fromId
                if (otherId in pool || otherId !in ctx.readable) continue
                val other = store.record(otherId) ?: continue
                if (other.ownerScope != parent.record.ownerScope || other.ownerId != parent.record.ownerId) continue
                if (versionReason(other, ctx) != null) continue
                pool[otherId] = Item(
                    other,
                    parent.score * EXPAND_FACTOR,
                    mutableListOf("沿关联从 #" + parent.record.id + " 带出来"),
                )
                added++
            }
        }
    }

    // 同一件事（「同一事件」关联连起来的）只留最合适的一条：分数高、可信度高、正文更完整。有争议的不合并，两条都要让模型看到
    private suspend fun dedupSameEvent(pool: LinkedHashMap<Long, Item>, dropped: MutableList<DroppedMemory>) {
        val ids = pool.keys.toList()
        val parent = HashMap<Long, Long>()
        ids.forEach { parent[it] = it }
        fun find(x: Long): Long {
            var r = x
            while (parent.getValue(r) != r) r = parent.getValue(r)
            var c = x
            while (parent.getValue(c) != r) {
                val next = parent.getValue(c)
                parent[c] = r
                c = next
            }
            return r
        }
        for (id in ids) {
            val item = pool.getValue(id)
            if (item.record.status == MemoryStatus.DISPUTED) continue
            for (link in store.linksOf(id)) {
                if (link.linkType != MemoryLinkType.SAME_EVENT) continue
                val otherId = if (link.fromId == id) link.toId else link.fromId
                val other = pool[otherId] ?: continue
                if (other.record.status == MemoryStatus.DISPUTED) continue
                parent[find(id)] = find(otherId)
            }
        }
        val groups = ids.groupBy { find(it) }
        val better = compareByDescending<Item> { it.score }
            .thenByDescending { it.record.confidence }
            .thenByDescending { it.record.content.length }
            .thenByDescending { it.record.id }
        for (members in groups.values) {
            if (members.size < 2) continue
            val items = members.map { pool.getValue(it) }.sortedWith(better)
            val keep = items.first()
            keep.reasons.add("同一件事只留这一条")
            for (loser in items.drop(1)) {
                dropped.add(DroppedMemory(loser.record, loser.score, "同一件事已选了更合适的一条（#" + keep.record.id + "）"))
                pool.remove(loser.record.id)
            }
        }
    }

    // 前几条全是同一天或同一主题时，从后面找一条不一样的提到最后一个位置
    private fun diversify(sorted: MutableList<Item>, limits: PostLimits) {
        val head = minOf(limits.diversityHead, limits.topK, sorted.size)
        if (head < 2) return
        val days = (0 until head).map { dayKey(sorted[it].record) }
        val topics = (0 until head).map { topicKey(sorted[it].record) }
        val sameDay = days.all { it != null && it == days[0] }
        val sameTopic = topics.all { it != null && it == topics[0] }
        if (!sameDay && !sameTopic) return
        val index = (head until sorted.size).firstOrNull { i ->
            val r = sorted[i].record
            (!sameDay || dayKey(r) != days[0]) && (!sameTopic || topicKey(r) != topics[0])
        } ?: return
        val pick = sorted.removeAt(index)
        pick.reasons.add(if (sameDay) "前几条都在同一天，换了一条不同日子的上来" else "前几条都是同一个主题，换了一条不同主题的上来")
        sorted.add(head - 1, pick)
    }

    private fun dayKey(r: MemoryRecordEntity): Long? {
        val t = r.eventTimeStart ?: return null
        val zone = try {
            ZoneId.of(r.timezone)
        } catch (e: Exception) {
            ZoneId.of("UTC")
        }
        return Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
    }

    private fun topicKey(r: MemoryRecordEntity): String? =
        MemoryListCodec.decode(r.topicTags).firstOrNull()?.lowercase()?.takeIf { it.isNotBlank() }

    companion object {
        // 沿关联带出来的记忆，分数按带出它的那条打个折，排在它后面
        const val EXPAND_FACTOR = 0.5
    }
}

// 回执存哪里，拆成接口是为了电脑上能用假的测
interface ReceiptSink {
    suspend fun save(receipts: List<MemoryRecallReceiptEntity>)
}

class DbReceiptSink(private val db: IslandDatabase) : ReceiptSink {
    override suspend fun save(receipts: List<MemoryRecallReceiptEntity>) {
        if (receipts.isNotEmpty()) db.memoryAuxDao().insertReceipts(receipts)
    }
}

// 每一轮把实际注入的记忆、以及被挡下的记忆和原因，都写进召回回执（检索调试页 P8-6 读这里）。
// queryText 是这一轮的查询词，sceneId 是这一轮的场景；不给就存空字符串
class RecallReceiptWriter(private val sink: ReceiptSink) {

    suspend fun write(
        requestId: String,
        now: Long,
        result: PostResult,
        queryText: String = "",
        sceneId: String = "",
    ) {
        val rows = ArrayList<MemoryRecallReceiptEntity>()
        for (m in result.injected) {
            val why = (m.reasons + listOfNotNull(m.marker?.let { "标记：$it" })).joinToString("；")
            rows.add(
                MemoryRecallReceiptEntity(
                    requestId = requestId,
                    memoryId = m.record.id,
                    rankNo = m.rank,
                    score = m.score,
                    picked = true,
                    reason = why.ifEmpty { "被选中" },
                    createdAt = now,
                    queryText = queryText,
                    sceneId = sceneId,
                ),
            )
        }
        result.dropped.forEachIndexed { index, d ->
            rows.add(
                MemoryRecallReceiptEntity(
                    requestId = requestId,
                    memoryId = d.record.id,
                    rankNo = result.injected.size + index + 1,
                    score = d.score,
                    picked = false,
                    reason = d.reason,
                    createdAt = now,
                    queryText = queryText,
                    sceneId = sceneId,
                ),
            )
        }
        sink.save(rows)
    }
}
