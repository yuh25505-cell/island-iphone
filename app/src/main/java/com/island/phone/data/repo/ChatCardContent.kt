package com.island.phone.data.repo

import java.util.Locale

// 聊天里几种卡片消息的内容（P9-1f），都存在消息的 content 里，用竖线隔开。
// 填的字里有竖线、换行时先换掉，免得切错
private fun clean(text: String): String = text.replace('|', '｜').replace('\n', ' ').replace('\r', ' ').trim()

// 位置：地点名、大概地址（可以没有）、真实经纬度（虚拟位置没有）。写成「地点名|地址」或「地点名|地址|纬度|经度」
data class LocationContent(
    val name: String,
    val address: String,
    val lat: Double? = null,
    val lng: Double? = null,
) {
    // 有经纬度就是真实位置，卡片上显示真实地图；没有就是虚拟位置，显示示意地图
    val real: Boolean get() = lat != null && lng != null

    fun encode(): String {
        val base = "${clean(name)}|${clean(address)}"
        val la = lat
        val ln = lng
        if (la == null || ln == null) return base
        return base + "|" + String.format(Locale.US, "%.6f", la) + "|" + String.format(Locale.US, "%.6f", ln)
    }

    companion object {
        fun parse(text: String): LocationContent? {
            val parts = text.split("|", limit = 4)
            if (parts[0].isBlank()) return null
            val address = parts.getOrElse(1) { "" }
            val la = parts.getOrNull(2)?.toDoubleOrNull()
            val ln = parts.getOrNull(3)?.toDoubleOrNull()
            return if (la != null && ln != null) {
                LocationContent(parts[0], address, la, ln)
            } else {
                LocationContent(parts[0], address)
            }
        }
    }
}

// 分享歌曲：歌名、歌手、附的一句话（可以没有）、封面图地址（可以没有）、音乐软件里的分享链接（可以没有）。
// 写成「歌名|歌手|附言|封面|链接」
data class MusicContent(
    val title: String,
    val artist: String,
    val note: String,
    val cover: String = "",
    val link: String = "",
) {
    fun encode(): String = listOf(title, artist, note, cover, link).joinToString("|") { clean(it) }

    companion object {
        fun parse(text: String): MusicContent? {
            val parts = text.split("|", limit = 5)
            if (parts[0].isBlank()) return null
            return MusicContent(
                parts[0],
                parts.getOrElse(1) { "" },
                parts.getOrElse(2) { "" },
                parts.getOrElse(3) { "" },
                parts.getOrElse(4) { "" },
            )
        }
    }
}

// 拍一拍：拍的人、被拍的人。写成「拍的人|被拍的人」
data class PatContent(val from: String, val target: String) {
    fun encode(): String = "${clean(from)}|${clean(target)}"

    // 界面上那一行：A 拍了拍 B；A 和 B 一样时是「A 拍了拍自己」
    fun line(): String = if (from == target) "$from 拍了拍自己" else "$from 拍了拍 $target"

    companion object {
        fun parse(text: String): PatContent? {
            val parts = text.split("|", limit = 2)
            if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
            return PatContent(parts[0], parts[1])
        }
    }
}
