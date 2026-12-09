package com.island.phone.ai.memory.merge

import java.security.MessageDigest

// 记忆内容的「指纹」和相似度。纯计算，不碰数据库和界面。
// 指纹：去掉标点、空格、大小写之后的正文算一个校验值，写入记忆表的 contentHash；两条记忆指纹一样，就是同一件事被重复记了。
// 相似度：两个字一组比较，得分 0 到 1。
object MemoryFingerprint {

    // 只留下文字和数字，其余（标点、空格、表情）一律去掉
    fun normalize(text: String): String = buildString {
        text.lowercase().forEach { if (Character.isLetterOrDigit(it)) append(it) }
    }

    fun hash(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(normalize(text).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // 两段文字有多像，0 到 1。任何一边是空的算 0
    fun dice(a: String, b: String): Double {
        val x = grams(normalize(a))
        val y = grams(normalize(b))
        if (x.isEmpty() || y.isEmpty()) return 0.0
        val pool = HashMap<String, Int>()
        x.forEach { pool.merge(it, 1, Int::plus) }
        var hit = 0
        y.forEach { g ->
            val n = pool[g] ?: 0
            if (n > 0) {
                hit++
                pool[g] = n - 1
            }
        }
        return 2.0 * hit / (x.size + y.size)
    }

    private fun grams(s: String): List<String> = when {
        s.isEmpty() -> emptyList()
        s.length == 1 -> listOf(s)
        else -> (0 until s.length - 1).map { s.substring(it, it + 2) }
    }
}
