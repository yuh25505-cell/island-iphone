package com.island.phone.app.chat.conversation

import com.island.phone.data.repo.MusicContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

// 把音乐软件分享出来的文字，整理成歌曲卡片：歌名、歌手、封面、分享链接。
// 顺序：先从分享文字里认；再打开分享链接读页面里的歌名和封面；网易云的链接再问一次网易云拿准确的封面；
// 都没拿到封面时，按歌名歌手去网易云搜同一首歌的封面。全程有网络就取，取不到的项就空着，不会卡住发送
object MusicResolve {
    private class Found(val title: String, val artist: String, val cover: String)

    private val coverCache = ConcurrentHashMap<String, String>()

    suspend fun fromShare(text: String, subject: String = "", artistHint: String = ""): MusicContent =
        withContext(Dispatchers.IO) {
            val song = parseSong(text)
            val link = song.url
            var title = song.title.ifBlank { subject.trim() }
            var artist = song.artist.ifBlank { artistHint.trim() }
            var cover = ""

            val page = if (link.isNotEmpty()) runCatching { CardNet.page(link) }.getOrNull() else null
            val landed = page?.url ?: link
            if (page != null) {
                val image = meta(page.html, "og:image")
                if (image.startsWith("http") && !genericImage(image)) cover = image
                if (title.isEmpty()) {
                    val raw = meta(page.html, "og:title").ifBlank { titleTag(page.html) }
                    val cleaned = raw.replace(SITE_TAIL, "").trim()
                    val dash = DASH.find(cleaned)
                    if (dash != null) {
                        title = dash.groupValues[1].trim()
                        if (artist.isEmpty()) artist = dash.groupValues[2].trim()
                    } else {
                        title = cleaned
                    }
                }
            }

            val id = neteaseId(landed)
            if (id != null) {
                val found = runCatching { neteaseDetail(id) }.getOrNull()
                if (found != null) {
                    if (title.isEmpty()) title = found.title
                    if (artist.isEmpty()) artist = found.artist
                    if (found.cover.isNotEmpty()) cover = found.cover
                }
            }
            if (cover.isEmpty() && title.isNotEmpty()) {
                cover = runCatching { neteaseSearch(title, artist) }.getOrNull()?.cover.orEmpty()
            }
            MusicContent(title.ifEmpty { "分享的歌曲" }, artist, "", sized(cover), link)
        }

    // 只有歌名歌手（角色发的歌、手动填的歌）时找封面：去网易云搜同一首歌。找不到返回空字符串
    suspend fun coverOf(title: String, artist: String): String = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext ""
        val key = "$title|$artist"
        coverCache[key]?.let { return@withContext it }
        val cover = sized(runCatching { neteaseSearch(title, artist) }.getOrNull()?.cover.orEmpty())
        coverCache[key] = cover
        cover
    }

    private val DASH = Regex("^(.+?)\\s*(?:—|–|\\s-\\s)\\s*(.+)$")
    private val SITE_TAIL = Regex(
        "\\s*[-_–—|·]\\s*(?:网易云音乐|QQ音乐|酷狗音乐|酷我音乐|汽水音乐|咪咕音乐|Apple Music|Spotify).*$",
        RegexOption.IGNORE_CASE,
    )

    private fun genericImage(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("logo") || low.contains("icon") || low.endsWith(".ico") || low.endsWith(".svg")
    }

    private fun sized(url: String): String {
        if (url.isEmpty()) return ""
        val https = url.replace("http://", "https://")
        return if ("music.126.net" in https && "?" !in https) "$https?param=400y400" else https
    }

    private fun meta(html: String, key: String): String {
        val k = Regex.escape(key)
        val before = Regex(
            "<meta[^>]+(?:property|name)\\s*=\\s*[\"']$k[\"'][^>]*content\\s*=\\s*[\"']([^\"']*)[\"']",
            RegexOption.IGNORE_CASE,
        )
        val after = Regex(
            "<meta[^>]+content\\s*=\\s*[\"']([^\"']*)[\"'][^>]*(?:property|name)\\s*=\\s*[\"']$k[\"']",
            RegexOption.IGNORE_CASE,
        )
        val raw = before.find(html)?.groupValues?.get(1) ?: after.find(html)?.groupValues?.get(1) ?: return ""
        return unescape(raw)
    }

    private fun titleTag(html: String): String {
        val raw = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1) ?: return ""
        return unescape(raw)
    }

    private fun unescape(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()

    private fun neteaseId(url: String): String? {
        if ("163" !in url) return null
        return Regex("(?:[?&]id=|/song/)(\\d{4,})").find(url)?.groupValues?.get(1)
    }

    private fun foundOf(song: JSONObject): Found {
        val artists = song.optJSONArray("artists") ?: song.optJSONArray("ar")
        val names = ArrayList<String>()
        if (artists != null) {
            for (i in 0 until artists.length()) {
                val name = artists.optJSONObject(i)?.optString("name").orEmpty()
                if (name.isNotBlank()) names.add(name)
            }
        }
        val album = song.optJSONObject("album") ?: song.optJSONObject("al")
        return Found(song.optString("name"), names.joinToString("/"), album?.optString("picUrl").orEmpty())
    }

    private fun neteaseDetail(id: String): Found? {
        val json = CardNet.json(
            "https://music.163.com/api/song/detail/?id=$id&ids=%5B$id%5D",
            referer = "https://music.163.com/",
        ) ?: return null
        val song = json.optJSONArray("songs")?.optJSONObject(0) ?: return null
        return foundOf(song)
    }

    private fun norm(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    private fun same(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || (x.length >= 2 && y.contains(x)) || (y.length >= 2 && x.contains(y))
    }

    // 搜同一首歌：歌名要对得上（歌手填了也要对得上），对不上宁可不要封面，不拿别的歌顶
    private fun neteaseSearch(title: String, artist: String): Found? {
        val key = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val json = CardNet.json(
            "https://music.163.com/api/search/get/web?csrf_token=&hlpretag=&hlposttag=&s=$key&type=1&offset=0&total=true&limit=6",
            referer = "https://music.163.com/",
        ) ?: return null
        val songs = json.optJSONObject("result")?.optJSONArray("songs") ?: return null
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val found = foundOf(song)
            if (!same(found.title, title)) continue
            if (artist.isNotBlank() && found.artist.isNotBlank() && !same(found.artist, artist) &&
                found.artist.split("/").none { same(it, artist) }
            ) continue
            val id = song.optLong("id")
            if (id <= 0L) continue
            return neteaseDetail(id.toString())
        }
        return null
    }
}
