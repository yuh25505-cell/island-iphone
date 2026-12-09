package com.island.phone.ai.memory.validate

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.ai.parse.MemoryCommitment
import com.island.phone.ai.parse.MemoryEventTime
import com.island.phone.ai.parse.PersonRef
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.TimePrecision
import java.time.ZoneId

// 校验过、可以交给写入那一步的一条记忆。时间已经换成毫秒，人物已经对到编号，状态已经定好。
// 感受（feeling）单独放着，不混进正文；怎么存进数据库由写入那一步（P6-6）定
class ValidatedMemory(
    // MemoryType 里的取值
    val memoryType: Int,
    val content: String,
    val feeling: String?,
    val eventStart: Long?,
    val eventEnd: Long?,
    // TimePrecision 里的取值
    val timePrecision: Int,
    // 时间依据：模型写的依据原样带过来；用来源时间补的写 source_time；日期认不出的写 unknown
    val timeBasis: String,
    // 模型写了一句认不出的日期（比如「某年春天」），原话留在这里，不丢，也不编成具体日期
    val rawTimeText: String?,
    val people: List<PersonRef>,
    val importance: Int,
    val confidence: Double,
    // MemoryStatus 里的取值：ACTIVE 或 PENDING（待确认）
    val status: Int,
    val topics: List<String>,
    val uncertainties: List<String>,
    val commitment: MemoryCommitment?,
    // 有日期的约定要由日历建提醒，日历还没做，先标「待关联约定」，日历做好后回填
    val needsCalendarLink: Boolean,
) {
    // 存进记忆的人物写法：对得上的用编号，对不上的写「unknown:名字」，名字不丢，也不凭名字新建人物
    fun peopleTokens(): List<String> = people.map { it.id ?: ("unknown:" + it.name) }
}

// 总纲 3.3 的校验：候选变成正式记忆之前，把时间、人物、约定、状态定下来。纯计算，不碰数据库和界面
object MemoryValidator {
    const val BASIS_SOURCE = "source_time"
    private const val BASIS_UNKNOWN = "unknown"

    fun validate(
        candidates: List<MemoryCandidate>,
        input: MemoryInput,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ValidatedMemory> = candidates.map { one(it, input, zone) }

    private fun one(c: MemoryCandidate, input: MemoryInput, zone: ZoneId): ValidatedMemory {
        val time = timeOf(c.eventTime, input, zone)
        val dated = c.isCommitment && c.commitment?.dueAt != null
        // 约定类型以「是不是约定」为准；其余类型模型写什么用什么，认不出的当普通事件
        val type = if (c.isCommitment) MemoryType.COMMITMENT else typeOf(c.memoryType)
        // 推测、不确定的：模型写了「不确定的地方」，或可信度是猜的默认值，都标待确认，不当确定事实
        val pending = c.uncertainties.isNotEmpty() || c.confidenceGuessed
        return ValidatedMemory(
            memoryType = type,
            content = c.content,
            feeling = c.feeling,
            eventStart = time.start,
            eventEnd = time.end,
            timePrecision = time.precision,
            timeBasis = time.basis,
            rawTimeText = time.raw,
            people = c.people,
            importance = c.importance,
            confidence = c.confidence,
            status = if (pending) MemoryStatus.PENDING else MemoryStatus.ACTIVE,
            topics = c.topics,
            uncertainties = c.uncertainties,
            commitment = c.commitment,
            needsCalendarLink = dated,
        )
    }

    private fun typeOf(text: String): Int = when (text.trim().lowercase()) {
        "event" -> MemoryType.EVENT
        "semantic", "fact" -> MemoryType.SEMANTIC
        "commitment" -> MemoryType.COMMITMENT
        "milestone" -> MemoryType.MILESTONE
        "preference" -> MemoryType.PREFERENCE
        "state" -> MemoryType.STATE
        else -> MemoryType.EVENT
    }

    private class TimeResult(
        val start: Long?,
        val end: Long?,
        val precision: Int,
        val basis: String,
        val raw: String?,
    )

    private fun timeOf(t: MemoryEventTime, input: MemoryInput, zone: ZoneId): TimeResult {
        // 模型没写时间（梦境一律没写）：用来源记录的起止时间补，依据写「来源时间」
        if (t.isEmpty) {
            return TimeResult(input.startTime, input.endTime, TimePrecision.SECOND, BASIS_SOURCE, null)
        }
        val start = MemoryTimeParser.parse(t.start)
        val end = MemoryTimeParser.parse(t.end)
        // 写了日期但一个都认不出：不编日期，也不用来源时间顶替（那件事可能发生在更早），原话留着
        if (start == null && end == null) {
            val raw = listOfNotNull(t.start, t.end).joinToString(" ~ ")
            return TimeResult(null, null, TimePrecision.UNKNOWN, BASIS_UNKNOWN, raw)
        }
        // 精度取「原话写到的最粗一档」，再不超过模型自己声明的精度：不会比原话更细
        val written = minOf(start?.precision ?: Int.MAX_VALUE, end?.precision ?: Int.MAX_VALUE)
        val cap = MemoryTimeParser.declaredPrecision(t.precision) ?: TimePrecision.SECOND
        val precision = minOf(written, cap)
        val unread = when {
            start == null -> t.start
            end == null -> t.end
            else -> null
        }?.trim()?.takeIf { it.isNotEmpty() }
        return TimeResult(
            start = start?.millis(zone, precision),
            end = end?.millis(zone, precision),
            precision = precision,
            basis = t.basis,
            raw = unread,
        )
    }
}
