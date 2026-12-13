package com.island.phone.data.repo

import java.math.BigDecimal

// 转账消息处理到哪一步了
object TransferStatus {
    const val PENDING = 0
    const val RECEIVED = 1
    const val RETURNED = 2
}

// 转账消息的内容，存在消息的 content 里，写成「金额(分)|状态|备注」。备注里可以有竖线，只按前两个竖线切
data class TransferContent(val cents: Long, val status: Int, val note: String) {
    fun encode(): String = "$cents|$status|$note"

    // 发给模型的金额（元）：整数不带小数点，有零头最多两位
    fun yuan(): String = BigDecimal.valueOf(cents).movePointLeft(2).stripTrailingZeros().toPlainString()

    // 发给模型的处理状态：pending 还没处理、accepted 已收下、returned 已退回
    fun statusWord(): String = when (status) {
        TransferStatus.RECEIVED -> "accepted"
        TransferStatus.RETURNED -> "returned"
        else -> "pending"
    }

    companion object {
        fun parse(text: String): TransferContent? {
            val parts = text.split("|", limit = 3)
            if (parts.size < 3) return null
            val cents = parts[0].toLongOrNull() ?: return null
            val status = parts[1].toIntOrNull() ?: return null
            return TransferContent(cents, status, parts[2])
        }
    }
}
