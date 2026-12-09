package com.island.phone.ai.memory.validate

import com.island.phone.data.db.memory.TimePrecision
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId

// 模型写的一句日期，认出来的各个部分。只认到「年、月、日、时分、秒」，认不出的整句不认，不猜。
class ParsedTime(
    val year: Int,
    val month: Int?,
    val day: Int?,
    val hour: Int?,
    val minute: Int?,
    val second: Int?,
) {
    // 这句话写到了多细（TimePrecision 里的取值）
    val precision: Int
        get() = when {
            second != null -> TimePrecision.SECOND
            minute != null -> TimePrecision.MINUTE
            day != null -> TimePrecision.DAY
            month != null -> TimePrecision.MONTH
            else -> TimePrecision.YEAR
        }

    // 换成毫秒时间戳。cap 是允许的最细精度：比它更细的部分一律去掉，所以不会比原话更细
    fun millis(zone: ZoneId, cap: Int = TimePrecision.SECOND): Long {
        val p = minOf(precision, cap)
        val m = if (p >= TimePrecision.MONTH) month ?: 1 else 1
        val d = if (p >= TimePrecision.DAY) day ?: 1 else 1
        val h = if (p >= TimePrecision.MINUTE) hour ?: 0 else 0
        val mi = if (p >= TimePrecision.MINUTE) minute ?: 0 else 0
        val s = if (p >= TimePrecision.SECOND) second ?: 0 else 0
        return LocalDateTime.of(year, m, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()
    }
}

object MemoryTimeParser {
    private val fraction = Regex("(:\\d{2})\\.\\d+")
    private val zoneSuffix = Regex("(Z|[+-]\\d{2}:?\\d{2})$")
    private val shape = Regex(
        "^(\\d{4})(?:-(\\d{1,2})(?:-(\\d{1,2})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?)?)?$",
    )

    // 认得出就给各个部分，认不出（「某年春天」「去年夏天」、日期不存在）给空
    fun parse(text: String?): ParsedTime? {
        if (text == null) return null
        var t = text.trim()
        if (t.isEmpty()) return null
        t = fraction.replace(t, "$1")
        t = t.replace('T', ' ')
        t = zoneSuffix.replace(t, "").trim()
        t = t.replace('年', '-').replace('月', '-').replace("日", "").replace("号", "")
        t = t.replace('/', '-').replace('.', '-').trim().trimEnd('-').trim()
        val m = shape.matchEntire(t) ?: return null
        val g = m.groupValues
        fun num(i: Int): Int? = g[i].takeIf { it.isNotEmpty() }?.toInt()
        val parsed = ParsedTime(g[1].toInt(), num(2), num(3), num(4), num(5), num(6))
        return try {
            // 借 LocalDateTime 检查这个日期存不存在（2 月 30 日、25 点都不行）
            parsed.millis(ZoneId.of("UTC"))
            if ((parsed.month ?: 1) !in 1..12) null else parsed
        } catch (e: DateTimeException) {
            null
        }
    }

    // 模型自己写的精度，换成 TimePrecision 的取值；认不出或写「未知」就是空，表示不限制
    fun declaredPrecision(text: String?): Int? = when (text?.trim()?.lowercase()) {
        "year" -> TimePrecision.YEAR
        "month" -> TimePrecision.MONTH
        "day" -> TimePrecision.DAY
        "hour", "minute" -> TimePrecision.MINUTE
        "second" -> TimePrecision.SECOND
        else -> null
    }
}
