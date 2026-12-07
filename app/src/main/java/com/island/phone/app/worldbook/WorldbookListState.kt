package com.island.phone.app.worldbook

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.worldbook.WorldbookImportResult
import com.island.phone.data.worldbook.WorldbookRepository
import com.island.phone.data.worldbook.WorldbookTransfer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

// 首页一张卡片要用的数据：一本书加它的条目数
data class WorldbookCardData(
    val book: WorldbookEntity,
    val entryCount: Int,
)

// 世界书首页的状态：读列表、新建、改名、复制、开关、删除、导出、导入。
// 导入可以是 json 文件，也可以是装着 json 的 zip；随时可以取消，取消时一条都不留（所有的书在同一个事务里）
class WorldbookListState(
    private val repo: WorldbookRepository,
    private val transfer: WorldbookTransfer,
    private val scope: CoroutineScope,
) {
    var cards by mutableStateOf<List<WorldbookCardData>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set

    var toastText by mutableStateOf("")
        private set
    var toastOn by mutableStateOf(false)

    var importing by mutableStateOf(false)
        private set
    var importPercent by mutableIntStateOf(0)
        private set
    var importFailed by mutableStateOf(false)

    var resultOn by mutableStateOf(false)
    var resultMessage by mutableStateOf("")
        private set

    // 点了「导出」之后，等文件选好再写，这里记着导出的是哪一本
    var exportId by mutableStateOf<Long?>(null)

    private var importJob: Job? = null

    fun reload() {
        scope.launch {
            cards = repo.books().map { WorldbookCardData(it, repo.entryCount(it.id)) }
            loaded = true
        }
    }

    fun say(text: String) {
        toastText = text
        toastOn = true
    }

    fun create(name: String) {
        scope.launch {
            val id = repo.createBook(name)
            say(if (id != null) "已新建" else "新建失败")
            WorldbookRevision.bump()
            reload()
        }
    }

    fun rename(id: Long, name: String) {
        scope.launch {
            val ok = repo.renameBook(id, name)
            say(if (ok) "已改名" else "改名失败")
            WorldbookRevision.bump()
            reload()
        }
    }

    fun copy(id: Long) {
        scope.launch {
            val newId = repo.copyBook(id)
            say(if (newId != null) "已复制" else "复制失败")
            WorldbookRevision.bump()
            reload()
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        scope.launch {
            repo.setBookEnabled(id, enabled)
            WorldbookRevision.bump()
            reload()
        }
    }

    fun delete(id: Long) {
        scope.launch {
            repo.deleteBook(id)
            say("已删除")
            WorldbookRevision.bump()
            reload()
        }
    }

    fun writeExport(context: Context, uri: Uri, id: Long) {
        scope.launch {
            val ok = writeWorldbookExport(context, transfer, uri, id)
            say(if (ok) "已导出" else "导出失败")
        }
    }

    // 导入：边读边报进度；随时可以取消，取消后一条都不留
    fun startImport(context: Context, uri: Uri) {
        if (importing) return
        importJob = scope.launch {
            importing = true
            importPercent = 0
            try {
                val total = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull()
                } ?: -1L
                val fallbackName = withContext(Dispatchers.IO) { fileBaseName(context, uri) }
                val input = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri) }
                if (input == null) {
                    importFailed = true
                } else {
                    val result = input.use { stream ->
                        transfer.import(stream, fallbackName) { done ->
                            if (total > 0) importPercent = ((done * 100) / total).toInt().coerceIn(0, 100)
                        }
                    }
                    if (result == null) importFailed = true else showResult(result)
                }
            } catch (e: CancellationException) {
                say("已取消导入")
                throw e
            } catch (e: Exception) {
                importFailed = true
            } finally {
                importing = false
                importJob = null
                WorldbookRevision.bump()
                reload()
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    // 文件名去掉后缀，当作没有书名的文件的书名
    private fun fileBaseName(context: Context, uri: Uri): String {
        var name: String? = null
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) name = it.getString(0)
                }
            }
        }
        val full = name ?: uri.lastPathSegment ?: ""
        return full.substringBeforeLast('.').ifBlank { "导入的世界书" }
    }

    private fun showResult(r: WorldbookImportResult) {
        val lines = mutableListOf<String>()
        if (r.books.size == 1) {
            val book = r.books.first()
            lines.add("「${book.name}」共 ${book.entryCount} 条")
        } else {
            lines.add("导入了 ${r.books.size} 本世界书，共 ${r.entryCount} 条")
            r.books.take(6).forEach { lines.add("「${it.name}」${it.entryCount} 条") }
            if (r.books.size > 6) lines.add("还有 ${r.books.size - 6} 本")
        }
        resultMessage = lines.joinToString("\n")
        resultOn = true
    }
}
