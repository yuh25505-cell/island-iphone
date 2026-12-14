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
    "migu.cn" in url -> "咪咕音乐"
    "music.apple.com" in url -> "Apple Music"
    "spotify" in url -> "Spotify"
    else -> "音乐"
}

private val FROM_TAIL = Regex("[（(]\\s*(?:来自|分享自)[^)）]*[)）]")
private val DASH = Regex("^(.+?)\\s*(?:—|–|\\s-\\s)\\s*(.+)$")

fun parseSong(text: String): SharedSong {
    val url = findUrl(text)
    val plain = text.replace(url, " ")
        .replace(Regex("[（(]?(来自)?@[^ )）]+[)）]?"), " ")
        .replace(FROM_TAIL, " ")
        .trim()
    val named = Regex("《(.+?)》").find(plain)
    if (named != null) {
        val artist = plain.substring(0, named.range.first)
            .replace(Regex("^(分享|我正在听|来听听|推荐你听)"), "")
            .replace(Regex("的(单曲|歌曲)?\\s*$"), "")
            .trim()
        return SharedSong(named.groupValues[1], artist, url)
    }
    val line = plain.trimEnd(':', '：', ' ').lines().firstOrNull { it.isNotBlank() }.orEmpty().trim()
    val dash = DASH.find(line)
    return if (dash != null) {
        SharedSong(dash.groupValues[1].trim(), dash.groupValues[2].trim(), url)
    } else {
        SharedSong("", "", url)
    }
}

// 从别的软件分享过来的文字，是不是一条歌曲分享：链接是认识的音乐软件，或者能认出歌名
fun looksLikeSong(text: String): Boolean {
    val url = findUrl(text)
    if (url.isEmpty()) return false
    return musicSource(url) != "音乐" || parseSong(text).title.isNotEmpty()
}
