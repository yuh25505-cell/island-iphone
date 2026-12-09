package com.island.phone.ai.memory.merge

import com.island.phone.ai.memory.validate.ValidatedMemory
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.TimePrecision
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// 合并时要改成什么样（由写入那一步 P6-6 真正写库）
class MergePlan(
    // 合并后的正文：空表示原来的正文不动（用户改过的、或新的内容原来已经包含的）
    val content: String?,
    // 人物、主题取并集
    val people: List<String>,
    val topics: List<String>,
    // 重要性和可信度取两边较高的
    val importance: Int,
    val confidence: Double,
)

// 一条新记忆对照已有记忆后的处理办法。每一种都要由写入那一步同一个事务里做完
sealed class DedupDecision {
    // 全新的一条，直接新增
    object Add : DedupDecision()

    // 内容指纹完全相同：不新增，只给原记忆加一条来源（来源条数就是确认次数）
    class Duplicate(val existingId: Long) : DedupDecision()

    // 同一件事的补充：合并进原记忆，加一条来源
    class Merge(val existingId: Long, val plan: MergePlan) : DedupDecision()

    // 同一事实出现新状态：新记忆新增并建立「取代」关系（supersedesId 指向旧的），
    // 旧的标「已被更新」、有效期截到 changeAt，新的有效期从 changeAt 开始；旧的保留不删
    class Supersede(val oldId: Long, val changeAt: Long) : DedupDecision()

    // 新记忆说的是更早的一段（和现在的事实相反但时间不同）：
    // 新增，有效期截到 validTo，不当作冲突
    class Historical(val validTo: Long) : DedupDecision()

    // 同一时间同一对象互相矛盾又解释不了：新增，新旧两条都标「有争议」，等用户确认
    class Dispute(val existingId: Long) : DedupDecision()
}

// 总纲 3.4 的去重合并。纯判断，不碰数据库。
// 只在同一个归属对象（同一个角色或群聊）的记忆里比，永远不跨角色合并：
// 就算调用方不小心传进来别人的记忆，这里也会先过滤掉。
// 不确定的地方一律按「新增」处理：宁可多记一条，不确定时不合并、不覆盖。
object MemoryDeduper {
    private val LIVE = setOf(MemoryStatus.ACTIVE, MemoryStatus.PENDING, MemoryStatus.DISPUTED)

    // 会随时间变化的「状态类」记忆；其余（事件、里程碑、约定）是「事件类」
    private val STATE_LIKE = setOf(MemoryType.STATE, MemoryType.PREFERENCE, MemoryType.SEMANTIC)

    // 事件类：内容得分超过这个就算说的是同一件事；主题也相近时可以降到较低的线
    private const val SAME_EVENT_SCORE = 0.6
    private const val SAME_EVENT_SCORE_WITH_TOPIC = 0.35
    private const val SAME_TOPIC = 0.5

    fun decide(
        memory: ValidatedMemory,
        ownerScope: Int,
        ownerId: Long,
        existing: List<MemoryRecordEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): DedupDecision {
        val pool = existing.filter { it.ownerScope == ownerScope && it.ownerId == ownerId && it.status in LIVE }
        val hash = MemoryFingerprint.hash(memory.content)
        pool.firstOrNull { it.contentHash == hash }?.let { return DedupDecision.Duplicate(it.id) }
        return if (memory.memoryType in STATE_LIKE) {
            stateDecision(memory, pool)
        } else {
            eventDecision(memory, pool, zone)
        }
    }

    // 事件类：人物有重叠、时间有重叠、内容相近，才当作同一件事的补充
    private fun eventDecision(m: ValidatedMemory, pool: List<MemoryRecordEntity>, zone: ZoneId): DedupDecision {
        val mine = windowOf(m.eventStart, m.eventEnd, m.timePrecision, zone) ?: return DedupDecision.Add
        val people = m.peopleTokens()
        val topics = topicSet(m.topics)
        var best: MemoryRecordEntity? = null
        var bestScore = 0.0
        for (r in pool) {
            if (r.memoryType != m.memoryType) continue
            val theirs = windowOf(r.eventTimeStart, r.eventTimeEnd, r.timePrecision, zoneOf(r.timezone, zone)) ?: continue
            if (!theirs.overlaps(mine)) continue
            if (!peopleOverlap(people, MemoryListCodec.decode(r.peopleIds))) continue
            val dice = MemoryFingerprint.dice(m.content, r.content)
            val topicScore = jaccard(topics, topicSet(MemoryListCodec.decode(r.topicTags)))
            val related = dice >= SAME_EVENT_SCORE ||
                (topicScore >= SAME_TOPIC && dice >= SAME_EVENT_SCORE_WITH_TOPIC)
            if (related && dice > bestScore) {
                best = r
                bestScore = dice
            }
        }
        val hit = best ?: return DedupDecision.Add
        return DedupDecision.Merge(hit.id, planOf(m, hit))
    }

    // 状态类：主题相同、人物有重叠的是同一个「事实」，再看时间先后：
    // 新的更晚→取代；新的更早→历史一段；开始时间一样但内容不同→有争议。
    // 没写时间或没写主题的，分不出先后、分不出是不是同一件事，直接新增
    private fun stateDecision(m: ValidatedMemory, pool: List<MemoryRecordEntity>): DedupDecision {
        val start = m.eventStart ?: return DedupDecision.Add
        val topics = topicSet(m.topics)
        if (topics.isEmpty()) return DedupDecision.Add
        val people = m.peopleTokens()
        val matches = pool.filter { r ->
            r.memoryType == m.memoryType &&
                r.eventTimeStart != null &&
                peopleOverlap(people, MemoryListCodec.decode(r.peopleIds)) &&
                jaccard(topics, topicSet(MemoryListCodec.decode(r.topicTags))) >= SAME_TOPIC
        }
        if (matches.isEmpty()) return DedupDecision.Add
        val latest = matches.maxByOrNull { it.eventTimeStart ?: Long.MIN_VALUE } ?: return DedupDecision.Add
        val latestStart = latest.eventTimeStart ?: return DedupDecision.Add
        return when {
            start > latestStart -> DedupDecision.Supersede(latest.id, start)
            start == latestStart -> DedupDecision.Dispute(latest.id)
            else -> {
                val next = matches.mapNotNull { it.eventTimeStart }.filter { it > start }.minOrNull() ?: latestStart
                DedupDecision.Historical(next)
            }
        }
    }

    private fun planOf(m: ValidatedMemory, r: MemoryRecordEntity): MergePlan {
        val people = (MemoryListCodec.decode(r.peopleIds) + m.peopleTokens()).distinct()
        val topics = (MemoryListCodec.decode(r.topicTags) + m.topics.map { it.trim() }.filter { it.isNotEmpty() }).distinct()
        return MergePlan(
            content = mergedText(m.content, r),
            people = people,
            topics = topics,
            importance = maxOf(r.importance, m.importance),
            confidence = maxOf(r.confidence, m.confidence),
        )
    }

    // 用户改过的正文不动；原来已经包含新内容的不动；新内容更完整就换成新的；否则接在后面
    private fun mergedText(newText: String, r: MemoryRecordEntity): String? {
        if (r.editedByUser) return null
        val old = MemoryFingerprint.normalize(r.content)
        val added = MemoryFingerprint.normalize(newText)
        return when {
            old.contains(added) -> null
            added.contains(old) -> newText.trim()
            else -> r.content.trim().trimEnd('。', '.', '！', '!', '；', ';') + "；" + newText.trim()
        }
    }

    // 人物有重叠：两边都没写人物也算；只有一边写了，不算
    private fun peopleOverlap(a: List<String>, b: List<String>): Boolean =
        (a.isEmpty() && b.isEmpty()) || a.any { it in b }

    private fun topicSet(list: List<String>): Set<String> =
        list.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val common = a.intersect(b).size
        return common.toDouble() / (a.size + b.size - common)
    }

    private fun zoneOf(name: String, fallback: ZoneId): ZoneId =
        runCatching { ZoneId.of(name) }.getOrDefault(fallback)

    // 一条记忆的「时间窗」：精度是天就是那一整天，是月就是那一整个月
    private class Window(val start: Long, val end: Long) {
        fun overlaps(o: Window): Boolean = start <= o.end && o.start <= end
    }

    private fun windowOf(start: Long?, end: Long?, precision: Int, zone: ZoneId): Window? {
        if (start == null) return null
        val last = maxOf(start, end ?: start)
        return Window(start, maxOf(start, edgeAfter(last, precision, zone) - 1))
    }

    private fun edgeAfter(ms: Long, precision: Int, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        val next = when (precision) {
            TimePrecision.YEAR -> t.truncatedTo(ChronoUnit.DAYS).withDayOfYear(1).plusYears(1)
            TimePrecision.MONTH -> t.truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1).plusMonths(1)
            TimePrecision.DAY -> t.truncatedTo(ChronoUnit.DAYS).plusDays(1)
            TimePrecision.MINUTE -> t.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            else -> t.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1)
        }
        return next.toInstant().toEpochMilli()
    }
}
