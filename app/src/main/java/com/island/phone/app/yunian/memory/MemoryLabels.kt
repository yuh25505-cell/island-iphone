package com.island.phone.app.yunian.memory

import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.TimePrecision
import java.time.Instant
import java.time.ZoneId

// 屿年记忆页里要显示的文字：类型、状态、来源、时间怎么写。都是给人看的中文，不改数据库里存的数字
object MemoryLabels {

    fun typeName(type: Int): String = when (type) {
        MemoryType.EVENT -> "事件"
        MemoryType.SEMANTIC -> "事实"
        MemoryType.COMMITMENT -> "约定"
        MemoryType.MILESTONE -> "里程碑"
        MemoryType.PREFERENCE -> "偏好"
        MemoryType.STATE -> "状态"
        else -> "其他"
    }

    fun statusName(status: Int): String = when (status) {
        MemoryStatus.ACTIVE -> "正常"
        MemoryStatus.PENDING -> "待确认"
        MemoryStatus.DISPUTED -> "有争议"
        MemoryStatus.SUPERSEDED -> "已被更新"
        MemoryStatus.ARCHIVED -> "已归档"
        else -> "已删除"
    }

    // 来源写的是 App 的英文名，认得的换成中文，不认得的原样显示
    fun sourceName(app: String): String = when (app) {
        "chat" -> "聊天"
        "meet" -> "相遇"
        "dream" -> "栖迟"
        "calendar" -> "日历"
        "forum" -> "论坛"
        "moments" -> "朋友圈"
        "manual" -> "手动提交"
        else -> app
    }

    // 排序和分月份用的时间：有事件时间用事件时间，没有就用记录时间
    fun sortTime(record: MemoryRecordEntity): Long = record.eventTimeStart ?: record.recordedAt

    private fun zoned(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

    fun monthKey(ms: Long): String {
        val d = zoned(ms)
        return "${d.year}-${d.monthValue}"
    }

    fun monthLabel(ms: Long): String {
        val d = zoned(ms)
        return "${d.year}年${d.monthValue}月"
    }

    // 一条记忆发生在什么时候：按时间精度写，精度只到年就只写年，不凭空写出具体日子
    fun timeText(record: MemoryRecordEntity): String {
        val start = record.eventTimeStart
            ?: return record.rawTimeText?.takeIf { it.isNotBlank() } ?: "时间不详"
        val d = zoned(start)
        return when (record.timePrecision) {
            TimePrecision.YEAR -> "${d.year}年"
            TimePrecision.MONTH -> "${d.year}年${d.monthValue}月"
            else -> "${d.monthValue}月${d.dayOfMonth}日"
        }
    }
}
