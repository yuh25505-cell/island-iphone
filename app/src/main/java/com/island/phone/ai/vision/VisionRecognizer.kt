package com.island.phone.ai.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.net.ApiConfig
import com.island.phone.net.ChatClient
import com.island.phone.net.ChatEvent
import com.island.phone.net.ChatImage
import com.island.phone.net.ChatMessage
import com.island.phone.net.ChatRequest
import com.island.phone.net.ChatRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

// 识图（P9-1d）：把一张本地图片交给「识图」接口，拿回画面描述。没配置识图接口、图片读不出、模型没按格式回，一律返回空字符串，不影响别的功能
class VisionRecognizer(context: Context, private val client: ChatClient = ChatClient()) {
    private val api = ApiStore(context.applicationContext)

    suspend fun config(): ApiConfig? =
        api.configFor(ApiKind.VISION)?.takeIf { it.baseUrl.isNotBlank() && it.model.isNotBlank() }

    suspend fun sticker(path: String, name: String): String =
        ask(path, STICKER_PROMPT + "\n\n本次设定\n用户给它起的名字：" + name)?.optString("description")?.trim().orEmpty()

    suspend fun photo(path: String): String {
        val json = ask(path, PHOTO_PROMPT) ?: return ""
        val description = json.optString("description").trim()
        val words = json.optString("text_in_image").trim()
        return if (description.isEmpty() || words.isEmpty()) description else "$description 画面里的文字：$words"
    }

    private suspend fun ask(path: String, prompt: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val config = config() ?: return@withContext null
            val image = load(path) ?: return@withContext null
            val reply = StringBuilder()
            client.chat(
                config = config,
                request = ChatRequest(messages = listOf(ChatMessage(ChatRole.USER, prompt, listOf(image)))),
                record = false,
            ).collect { event ->
                when (event) {
                    is ChatEvent.Delta -> reply.append(event.text)
                    is ChatEvent.Retrying -> reply.setLength(0)
                    is ChatEvent.Done -> Unit
                }
            }
            val start = reply.indexOf("{")
            val end = reply.lastIndexOf("}")
            if (start < 0 || end <= start) null else JSONObject(reply.substring(start, end + 1))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // 缩到长边 1024 以内、铺白底转成 JPEG 再发；动图只取第一帧
    private fun load(path: String): ChatImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE * 2) sample *= 2
        val decoded = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
        val width = (decoded.width * scale).toInt().coerceAtLeast(1)
        val height = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
        val flat = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(scaled, 0f, 0f, null)
        }
        val out = ByteArrayOutputStream()
        flat.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return ChatImage("image/jpeg", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
    }

    private companion object {
        const val MAX_SIDE = 1024

        // 正文照 docs/预设提示词/06 里「C-识图·表情包入库」「C-识图」两段
        val STICKER_PROMPT = """
            这一次：要给一张表情包写下它的画面内容，让看不到图的人也能知道这张表情包画的是什么。
            只写看得到的：画的是谁或什么，什么表情，什么动作，是什么风格，上面的配字。配字原样抄进去，写成「配字：……」。不重复名字，不写感受，不写适合在什么时候发。一句话，不换行。
            只输出一个 JSON 对象，前后不写任何字，不包代码块。结构符号用半角；文字里的引号用「」。
            {"description":"二十到六十字的画面内容，配字也写在里面"}
        """.trimIndent()

        val PHOTO_PROMPT = """
            这一次：有人发来了一张照片。要把照片里的内容如实写下来，让看不到照片的人也能知道这张照片是什么样。
            只写看得到的：拍了什么、谁在画面里、在哪、什么光线、什么角度、有什么颜色、哪里糊了、画面里有没有文字。画面里的文字原样抄下来。人只写外貌、表情、动作、穿着，不猜身份，不评价好不好看。不写感受，不写对照片的回复。
            只输出一个 JSON 对象，前后不写任何字，不包代码块。结构符号用半角；文字里的引号用「」。
            {"description":"八十到二百字的画面描述","text_in_image":"画面里的文字，原样抄写，没有写空字符串","kind":"photo"}
        """.trimIndent()
    }
}
