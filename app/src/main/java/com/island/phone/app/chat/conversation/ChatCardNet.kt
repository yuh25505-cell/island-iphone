package com.island.phone.app.chat.conversation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// 位置卡片的地图图片、歌曲卡片的封面图都靠这里取：小网络请求 + 图片缓存（内存一份、手机缓存文件夹一份）

const val CARD_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

class CardPage(val url: String, val html: String)

fun sha1Hex(text: String): String =
    MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

object CardNet {
    // 取一个地址的内容，最多跟 6 次跳转（短链接会跳）；返回最后落地的地址和内容
    fun bytes(
        start: String,
        limit: Int = 600_000,
        agent: String = CARD_AGENT,
        referer: String? = null,
    ): Pair<String, ByteArray>? {
        var current = start
        repeat(6) {
            if (!current.startsWith("http://") && !current.startsWith("https://")) return null
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 5000
                conn.readTimeout = 6000
                conn.setRequestProperty("User-Agent", agent)
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (referer != null) conn.setRequestProperty("Referer", referer)
                val code = conn.responseCode
                if (code in 300..399) {
                    val next = conn.getHeaderField("Location") ?: return null
                    current = URL(URL(current), next).toString()
                } else {
                    if (code !in 200..299) return null
                    val out = ByteArrayOutputStream()
                    conn.inputStream.use { stream ->
                        val buffer = ByteArray(8192)
                        while (out.size() < limit) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                    }
                    return current to out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    fun page(start: String, agent: String = CARD_AGENT, referer: String? = null): CardPage? {
        val got = bytes(start, 600_000, agent, referer) ?: return null
        return CardPage(got.first, String(got.second, Charsets.UTF_8))
    }

    fun json(start: String, referer: String? = null, agent: String = CARD_AGENT): JSONObject? {
        val got = page(start, agent, referer) ?: return null
        return runCatching { JSONObject(got.html) }.getOrNull()
    }
}

object CardImages {
    private val memory = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun peek(key: String): Bitmap? = memory.get(key)

    fun put(key: String, bitmap: Bitmap) {
        memory.put(key, bitmap)
    }

    fun dir(context: Context, name: String): File = File(context.cacheDir, name).apply { mkdirs() }

    // 网上的一张图：先看手机缓存文件夹，没有再下载；下回来的不是图片就删掉
    suspend fun remote(context: Context, url: String, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(dir(context, "card_images"), sha1Hex(url))
        if (!file.exists() || file.length() == 0L) {
            val got = runCatching { CardNet.bytes(url, 3_000_000) }.getOrNull() ?: return@withContext null
            runCatching { file.writeBytes(got.second) }
        }
        val bitmap = decode(file, maxSide)
        if (bitmap == null) file.delete()
        bitmap
    }

    private fun decode(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

// 界面里取一张图：内存里有就立刻有，没有就在后台取，取到再显示
@Composable
fun rememberCardBitmap(key: String, loader: suspend (Context) -> Bitmap?): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val state = produceState<ImageBitmap?>(CardImages.peek(key)?.asImageBitmap(), key) {
        if (value == null) {
            val bitmap = loader(context)
            if (bitmap != null) {
                CardImages.put(key, bitmap)
                value = bitmap.asImageBitmap()
            }
        }
    }
    return state.value
}
