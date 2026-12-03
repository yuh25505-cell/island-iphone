package com.island.phone.net

import android.content.Context
import android.net.Uri
import com.island.phone.data.settings.SystemPrefsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// 开发者开关打开时，把每次模型的原始回复存成一个文本文件，挑出来放进解析样本库。
// 一个文件就是一次回复，不加任何多余的字。只留最近 200 个
class RawReplySaver(private val context: Context) {

    suspend fun save(config: ApiConfig, text: String) {
        if (text.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (!SystemPrefsStore.saveRawRepliesEnabled(context)) return@runCatching
                val dir = folder(context)
                dir.mkdirs()
                val time = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
                val model = config.model.replace(Regex("[^A-Za-z0-9._-]"), "-").take(40)
                File(dir, "${time}_$model.txt").writeText(text, Charsets.UTF_8)
                trim(dir)
            }
        }
    }

    private fun trim(dir: File) {
        val files = dir.listFiles { f -> f.isFile }?.sortedBy { it.name } ?: return
        if (files.size <= KEEP) return
        files.take(files.size - KEEP).forEach { it.delete() }
    }

    companion object {
        private const val KEEP = 200

        fun folder(context: Context): File = File(context.filesDir, "raw_replies")

        fun count(context: Context): Int =
            folder(context).listFiles { f -> f.isFile }?.size ?: 0

        suspend fun exportZip(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val files = folder(context).listFiles { f -> f.isFile }?.sortedBy { it.name } ?: emptyList()
                val out = context.contentResolver.openOutputStream(uri) ?: error("cannot open")
                ZipOutputStream(out).use { zip ->
                    for (f in files) {
                        zip.putNextEntry(ZipEntry(f.name))
                        zip.write(f.readBytes())
                        zip.closeEntry()
                    }
                }
            }.isSuccess
        }

        suspend fun clear(context: Context) {
            withContext(Dispatchers.IO) {
                folder(context).listFiles()?.forEach { it.delete() }
            }
        }
    }
}
