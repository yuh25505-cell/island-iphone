package com.island.phone.data.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

sealed interface ImportResult {
    data class Text(val text: String) : ImportResult
    data object Unsupported : ImportResult
    data object Empty : ImportResult
    data object Failed : ImportResult
}

// 把 txt 或 docx 文件里的文字读出来，给人设正文用。不用任何额外的库：
// docx 本质是一个压缩包，里面的 word/document.xml 存着正文，直接读它就行。
object PersonaTextImporter {
    private const val MAX_BYTES = 20 * 1024 * 1024
    private const val MAX_CHARS = 200_000
    private const val DOCX_ENTRY = "word/document.xml"

    suspend fun read(context: Context, uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val name = displayName(context, uri).lowercase()
            val bytes = resolver.openInputStream(uri)?.use { readLimited(it) } ?: return@withContext ImportResult.Failed
            val text = when {
                name.endsWith(".docx") -> extractDocx(ByteArrayInputStream(bytes))
                name.endsWith(".txt") -> decodeText(bytes)
                // 文件名没有后缀时，看内容：压缩包开头是 PK
                looksLikeZip(bytes) -> extractDocx(ByteArrayInputStream(bytes))
                else -> return@withContext ImportResult.Unsupported
            } ?: return@withContext ImportResult.Failed
            val cleaned = tidy(text)
            if (cleaned.isEmpty()) ImportResult.Empty else ImportResult.Text(cleaned)
        } catch (e: Exception) {
            ImportResult.Failed
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) return it.getString(0) ?: ""
            }
        }
        return uri.lastPathSegment ?: ""
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw IllegalStateException("too big")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    // 先按带标记的 UTF-8 / UTF-16 认，再严格按 UTF-8 试，不行就当成 GBK（国内的 txt 很多是这个）
    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: Exception) {
            String(bytes, Charset.forName("GBK"))
        }
    }

    // 读 docx 的正文：每个段落结尾换行，制表符和手动换行也照样保留
    fun extractDocx(input: InputStream): String? {
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.name != DOCX_ENTRY) entry = zip.nextEntry
            if (entry == null) return null
            val parser = Xml.newPullParser()
            parser.setInput(zip, null)
            val sb = StringBuilder()
            var inText = false
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && sb.length < MAX_CHARS) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "w:t" -> inText = true
                        "w:tab" -> sb.append('\t')
                        "w:br", "w:cr" -> sb.append('\n')
                    }
                    XmlPullParser.TEXT -> if (inText) sb.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "w:t" -> inText = false
                        "w:p" -> sb.append('\n')
                    }
                }
                event = parser.next()
            }
            return sb.toString()
        }
    }

    // 统一换行，连着三个以上的空行压成一个空行，去掉头尾空白
    fun tidy(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
}
