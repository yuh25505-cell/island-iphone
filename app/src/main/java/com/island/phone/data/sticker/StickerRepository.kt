package com.island.phone.data.sticker

import android.content.Context
import android.net.Uri
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.files.mediaDir
import com.island.phone.net.HttpClients
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

sealed interface StickerImportState {
    data class Running(val title: String, val done: Int, val total: Int, val failed: Int) : StickerImportState
    data class Finished(val added: Int, val existed: Int, val failed: Int, val cancelled: Boolean) : StickerImportState
    object Unreadable : StickerImportState
}

// 表情包库的存取（P9-1d）：分组、表情包的增删改移、导入文件（docx / json）、粘贴导入（一行一个「名字：网址」）、发进聊天时复制一份。只管存取，不碰界面。
// 图片原样存进软件图片文件夹的 stickers 里（跟着备份走，动图不被破坏）；数据库只记文件名
class StickerRepository(private val context: Context, private val db: IslandDatabase) {
    private val dao get() = db.stickerDao()
    private val importScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var importJob: Job? = null
    private val importMutable = MutableStateFlow<StickerImportState?>(null)
    val importState: StateFlow<StickerImportState?> = importMutable

    private val client by lazy {
        HttpClients.shared.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private fun dir(): File = File(context.mediaDir(), "stickers").apply { mkdirs() }

    fun pathOf(sticker: StickerEntity): String = File(dir(), sticker.fileName).absolutePath

    suspend fun groups(): List<StickerGroupEntity> = dao.groups()

    suspend fun all(): List<StickerEntity> = dao.all()

    // 给模型看的清单（P9-1f 接入）：识图没开每行只有名字，开了每行是「名字｜画面内容」
    suspend fun manifest(withDescription: Boolean): List<String> = dao.all().map {
        if (withDescription && it.description.isNotEmpty()) "${it.name}｜${it.description}" else it.name
    }

    // ---------- 分组 ----------

    suspend fun addGroup(rawName: String): Long {
        val name = StickerNames.cleanGroup(rawName)
        if (name.isEmpty()) return 0L
        dao.groupIdByName(name)?.let { return it }
        val id = dao.insertGroup(
            StickerGroupEntity(name = name, sortOrder = dao.maxGroupOrder() + 1, createdAt = System.currentTimeMillis()),
        )
        StickerRevision.bump()
        return if (id > 0) id else (dao.groupIdByName(name) ?: 0L)
    }

    suspend fun renameGroup(id: Long, rawName: String): Boolean {
        val name = StickerNames.cleanGroup(rawName)
        if (name.isEmpty()) return false
        val ok = dao.renameGroup(id, name) > 0
        if (ok) StickerRevision.bump()
        return ok
    }

    // 往左（-1）或往右（+1）挪一格
    suspend fun moveGroup(id: Long, delta: Int) {
        val list = dao.groups().toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.size - 1)
        if (to == from) return
        val group = list.removeAt(from)
        list.add(to, group)
        list.forEachIndexed { index, item -> dao.setGroupOrder(item.id, index) }
        StickerRevision.bump()
    }

    // 删分组：里面的表情包变成没分组，不删表情包
    suspend fun deleteGroup(id: Long) {
        dao.ungroup(id)
        dao.deleteGroup(id)
        StickerRevision.bump()
    }

    // ---------- 表情包 ----------

    // 存一张图。名字全库不重复，重名自动在后面加序号；不是图片返回空
    suspend fun addImage(
        bytes: ByteArray,
        wantedName: String,
        description: String,
        groupId: Long,
        sourceKey: String,
        createdAt: Long = System.currentTimeMillis(),
    ): StickerEntity? = withContext(Dispatchers.IO) {
        val ext = StickerBytes.extension(bytes) ?: return@withContext null
        val fileName = UUID.randomUUID().toString().replace("-", "") + "." + ext
        val file = File(dir(), fileName)
        try {
            file.writeBytes(bytes)
        } catch (e: Exception) {
            file.delete()
            return@withContext null
        }
        val base = StickerNames.clean(wantedName).ifEmpty { "表情" }
        val note = StickerNames.cleanDescription(description)
        var n = 1
        while (n < 5000) {
            val name = if (n == 1) base else base + n
            val row = StickerEntity(
                groupId = groupId,
                name = name,
                fileName = fileName,
                description = note,
                sourceKey = sourceKey,
                createdAt = createdAt,
                lastUsedAt = 0L,
            )
            val id = dao.insert(row)
            if (id > 0) {
                StickerRevision.bump()
                return@withContext row.copy(id = id)
            }
            n++
        }
        file.delete()
        null
    }

    suspend fun rename(id: Long, rawName: String): Boolean {
        val base = StickerNames.clean(rawName)
        if (base.isEmpty()) return false
        var n = 1
        while (n < 5000) {
            val name = if (n == 1) base else base + n
            if (dao.rename(id, name) > 0) {
                StickerRevision.bump()
                return true
            }
            n++
        }
        return false
    }

    suspend fun move(ids: List<Long>, groupId: Long) {
        if (ids.isEmpty()) return
        ids.chunked(500).forEach { dao.move(it, groupId) }
        StickerRevision.bump()
    }

    suspend fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.chunked(500)) {
            val names = dao.fileNames(chunk)
            dao.delete(chunk)
            withContext(Dispatchers.IO) {
                names.forEach { runCatching { File(dir(), it).delete() } }
            }
        }
        StickerRevision.bump()
    }

    suspend fun markUsed(id: Long) {
        dao.touch(id, System.currentTimeMillis())
        StickerRevision.bump()
    }

    // 发进聊天：复制一份放进聊天图片文件夹，这样以后删了表情包库里的图，聊天记录里的还在；删这条消息时复制的那份跟着删
    suspend fun copyForChat(sticker: StickerEntity): String? = withContext(Dispatchers.IO) {
        try {
            val source = File(dir(), sticker.fileName)
            if (!source.exists()) return@withContext null
            val chatDir = File(context.mediaDir(), "chat").apply { mkdirs() }
            val target = File(chatDir, "${System.currentTimeMillis()}_s${sticker.id}.${source.extension}")
            source.copyTo(target, overwrite = true)
            target.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    // ---------- 导入 ----------

    // 导入文件（docx / json / txt）：分组按文件里写的来
    fun startImport(uri: Uri) {
        if (importMutable.value is StickerImportState.Running) return
        importMutable.value = StickerImportState.Running("", 0, 0, 0)
        importJob = importScope.launch {
            val parsed = try {
                StickerFileParser.parse(context, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            runImport(parsed, null)
        }
    }

    // 粘贴导入：一行一个「名字：网址」，全部存进指定分组（0 是未分组）
    fun startPasteImport(text: String, groupId: Long) {
        if (text.isBlank()) return
        if (importMutable.value is StickerImportState.Running) return
        importMutable.value = StickerImportState.Running("", 0, 0, 0)
        importJob = importScope.launch {
            val parsed = try {
                StickerFileParser.parseTextLines(text, "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            runImport(parsed, groupId)
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    fun dismissImport() {
        if (importMutable.value !is StickerImportState.Running) importMutable.value = null
    }

    // fixedGroup 不为空时所有表情包都存进这个分组，为空时按每个表情包自己带的分组名建分组
    private suspend fun runImport(parsed: StickerFileParser.Parsed?, fixedGroup: Long?) {
        if (parsed == null || parsed.entries.isEmpty()) {
            importMutable.value = StickerImportState.Unreadable
            return
        }
        val known = dao.sourceKeys().toHashSet()
        val seen = HashSet<String>()
        val todo = ArrayList<StickerFileParser.Entry>()
        var existed = 0
        for (entry in parsed.entries) {
            if (entry.key in known || !seen.add(entry.key)) existed++ else todo.add(entry)
        }
        val total = todo.size
        val done = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val added = AtomicInteger(0)
        fun publish() {
            importMutable.value = StickerImportState.Running(parsed.title, done.get(), total, failed.get())
        }
        publish()

        val groupIds = HashMap<String, Long>()
        val groupLock = Mutex()
        suspend fun groupFor(name: String): Long {
            if (name.isEmpty()) return 0L
            return groupLock.withLock { groupIds.getOrPut(name) { addGroup(name) } }
        }

        val gate = Semaphore(6)
        val base = System.currentTimeMillis()
        var cancelled = false
        try {
            coroutineScope {
                todo.forEachIndexed { index, entry ->
                    launch {
                        gate.withPermit {
                            val bytes = entry.bytes ?: entry.url?.let { download(it) }
                            if (bytes == null) {
                                failed.incrementAndGet()
                            } else {
                                val row = addImage(
                                    bytes = bytes,
                                    wantedName = entry.name,
                                    description = entry.description,
                                    groupId = fixedGroup ?: groupFor(entry.group),
                                    sourceKey = entry.key,
                                    createdAt = base + index,
                                )
                                if (row == null) failed.incrementAndGet() else added.incrementAndGet()
                            }
                            done.incrementAndGet()
                            publish()
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        StickerRevision.bump()
        importMutable.value = StickerImportState.Finished(added.get(), existed, failed.get(), cancelled)
    }

    // 下载一张图，失败重试一次；取消导入时立刻中断
    private suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        repeat(2) {
            val job = coroutineContext[Job]
            var handle: kotlinx.coroutines.DisposableHandle? = null
            try {
                val call = client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build())
                handle = job?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }
                call.execute().use { response ->
                    val body = response.body
                    if (response.isSuccessful && body != null && body.contentLength() <= MAX_DOWNLOAD) {
                        val bytes = body.bytes()
                        if (bytes.isNotEmpty() && bytes.size <= MAX_DOWNLOAD) return@withContext bytes
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 这一次没下成，下面检查是不是被取消了，没取消就再试一次
            } finally {
                handle?.dispose()
            }
            ensureActive()
        }
        null
    }

    private companion object {
        const val MAX_DOWNLOAD = 15L * 1024 * 1024
    }
}
