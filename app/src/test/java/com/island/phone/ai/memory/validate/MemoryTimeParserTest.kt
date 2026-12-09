package com.island.phone.ai.memory.validate

import com.island.phone.data.db.memory.TimePrecision
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryTimeParserTest {
    private val utc = ZoneId.of("UTC")

    private fun ms(y: Int, m: Int = 1, d: Int = 1, h: Int = 0, mi: Int = 0, s: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, mi, s).atZone(utc).toInstant().toEpochMilli()

    private fun precisionOf(text: String): Int? = MemoryTimeParser.parse(text)?.precision

    @Test
    fun precisionFollowsHowMuchWasWritten() {
        assertEquals(TimePrecision.YEAR, precisionOf("2025"))
        assertEquals(TimePrecision.MONTH, precisionOf("2025-03"))
        assertEquals(TimePrecision.DAY, precisionOf("2025-03-04"))
        assertEquals(TimePrecision.MINUTE, precisionOf("2025-03-04 10:30"))
        assertEquals(TimePrecision.SECOND, precisionOf("2025-03-04T10:30:15"))
    }

    @Test
    fun chineseAndSlashWritingsAreRead() {
        assertEquals(TimePrecision.DAY, precisionOf("2025年3月4日"))
        assertEquals(TimePrecision.MONTH, precisionOf("2025年3月"))
        assertEquals(TimePrecision.DAY, precisionOf("2025/3/4"))
        assertEquals(TimePrecision.DAY, precisionOf("2025.03.04"))
    }

    @Test
    fun zoneAndFractionSuffixesAreDropped() {
        assertEquals(TimePrecision.SECOND, precisionOf("2025-03-04T10:30:15.123Z"))
        assertEquals(TimePrecision.SECOND, precisionOf("2025-03-04T10:30:00+08:00"))
    }

    @Test
    fun unreadableTextIsNotGuessed() {
        assertNull(MemoryTimeParser.parse(null))
        assertNull(MemoryTimeParser.parse(""))
        assertNull(MemoryTimeParser.parse("某年春天"))
        assertNull(MemoryTimeParser.parse("去年夏天"))
        assertNull(MemoryTimeParser.parse("昨天"))
    }

    @Test
    fun datesThatDoNotExistAreNotRead() {
        assertNull(MemoryTimeParser.parse("2025-02-30"))
        assertNull(MemoryTimeParser.parse("2025-13-01"))
        assertNull(MemoryTimeParser.parse("2025-03-04 25:00"))
    }

    @Test
    fun millisNeverGoesFinerThanTheCap() {
        val t = MemoryTimeParser.parse("2025-03-04 10:30:15")
        assertNotNull(t)
        assertEquals(ms(2025, 3, 4, 10, 30, 15), t!!.millis(utc))
        assertEquals(ms(2025, 3, 4), t.millis(utc, TimePrecision.DAY))
        assertEquals(ms(2025, 3, 1), t.millis(utc, TimePrecision.MONTH))
        assertEquals(ms(2025, 1, 1), t.millis(utc, TimePrecision.YEAR))
    }

    @Test
    fun coarseWritingsFillTheRestWithTheStartOfThePeriod() {
        assertEquals(ms(2025, 3, 1), MemoryTimeParser.parse("2025-03")!!.millis(utc))
        assertEquals(ms(2025, 1, 1), MemoryTimeParser.parse("2025")!!.millis(utc))
    }

    @Test
    fun declaredPrecisionIsReadFromTheModelsWords() {
        assertEquals(TimePrecision.YEAR, MemoryTimeParser.declaredPrecision("year"))
        assertEquals(TimePrecision.DAY, MemoryTimeParser.declaredPrecision("Day"))
        assertEquals(TimePrecision.MINUTE, MemoryTimeParser.declaredPrecision("hour"))
        assertNull(MemoryTimeParser.declaredPrecision("unknown"))
        assertNull(MemoryTimeParser.declaredPrecision(null))
        assertNull(MemoryTimeParser.declaredPrecision("随便写的"))
    }
}
