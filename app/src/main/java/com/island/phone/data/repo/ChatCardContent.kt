package com.island.phone.data.repo

// 聊天里几种卡片消息的内容（P9-1f），都存在消息的 content 里，用竖线隔开。
// 填的字里有竖线、换行时先换掉，免得切错
private fun clean(text: String): String = text.replace('|', '｜').replace('\n', ' ').replace('\r', ' ').trim()

// 位置：地点名、大概地址（可以没有）。写成「地点名|地址」
data class LocationContent(val name: String, val address: String) {
    fun encode(): String = "${clean(name)}|${clean(address)}"

    companion object {
        fun parse(text: String): LocationContent? {
            val parts = text.split("|", limit = 2)
            if (parts[0].isBlank()) return null
            return LocationContent(parts[0], parts.getOrElse(1) { "" })
        }
    }
}

// 分享歌曲：歌名、歌手、附的一句话（可以没有）。写成「歌名|歌手|附言」
data class MusicContent(val title: String, val artist: String, val note: String) {
    fun encode(): String = "${clean(title)}|${clean(artist)}|${clean(note)}"

    companion object {
        fun parse(text: String): MusicContent? {
            val parts = text.split("|", limit = 3)
            if (parts[0].isBlank()) return null
            return MusicContent(parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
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
