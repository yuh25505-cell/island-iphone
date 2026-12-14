package com.island.phone.app.chat.conversation

// 从音乐软件“分享/复制链接”得到的文字里认出歌名、歌手、链接
class SharedSong(val title: String, val artist: String, val url: String)

private val URL = Regex("https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")

fun findUrl(text: String): String = URL.find(text)?.value.orEmpty()

fun musicSource(url: String): String = when {
    "163cn.tv" in url || "music.163.com" in url -> "网易云音乐"
    "y.qq.com" in url -> "QQ音乐"
    "kugou.com" in url -> "酷狗音乐"
    "kuwo.cn" in url -> "酷我音乐"
    "qishui" in url -> "汽水音乐"
    "music.apple.com" in url -> "Apple Music"
    "spotify" in url -> "Spotify"
    else -> "音乐"
}

fun parseSong(text: String): SharedSong {
    val url = findUrl(text)
    val plain = text.replace(url, " ")
        .replace(Regex("[（(]?(来自)?@[^ )）]+[)）]?"), " ")
        .trim()
    val named = Regex("《(.+?)》").find(plain)
    if (named != null) {
        val artist = plain.substring(0, named.range.first)
            .removePrefix("分享")
            .replace(Regex("的(单曲|歌曲)\\s*$"), "")
            .trim()
        return SharedSong(named.groupValues[1], artist, url)
    }
    val parts = plain.trimEnd(':', '：', ' ').split(" - ")
    return if (parts.size == 2) SharedSong(parts[0].trim(), parts[1].trim(), url) else SharedSong("", "", url)
}
