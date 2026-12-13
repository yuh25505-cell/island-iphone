package com.island.phone.data.sticker

import android.content.Context
import android.net.Uri
import com.island.phone.ai.vision.VisionRecognizer
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.db.sticker.findSent
import com.island.phone.data.files.mediaDir
import com.island.phone.data.settings.StickerPrefsStore
import com.island.phone.net.HttpClients
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.UnknownServiceException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

sealed interface StickerImportState {
    data class Running(val title: String, val done: Int, val total: Int, val failed: Int) : StickerImportState
    data class Finished(val added: Int, val existed: Int, val failed: Int, val cancelled: Boolean) : StickerImportState
    object Unreadable : StickerImportState
}

// 表情包库的存取（P9-1d）：分组、表情包的增删改移、导入文件（docx / json）、粘贴导入（一行一个「名字：网址」）、发进聊天时复制一份、识图。只管存取，不碰界面。
// 图片原样存进软件图片文件夹的 stickers 里（跟着备份走，动图不被破坏）；数据库只记文件名
class StickerRepository(private val context: Context, private val db: IslandDatabase) {
    private val dao get() = db.stickerDao()
    private val importScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var importJob: Job? = null
    private val importMutable = MutableStateFlow<StickerImportState?>(null)
    val importState: StateFlow<StickerImportState?> = importMutable
    private val recognizer by lazy { VisionRecognizer(context) }
    private val prefs by lazy { StickerPrefsStore(context) }

    // 连接池放大：同时下载很多张时，不用反复重新握手
    private val importPool by lazy { ConnectionPool(32, 2, TimeUnit.MINUTES) }

    // 第一遍用：连不上、卡住的很快放弃，别拖着大家
    private val quickClient by lazy {
        HttpClients.shared.newBuilder()
            .connectionPool(importPool)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // 补跑用：慢一点、有耐心
    private val client by lazy {
        HttpClients.shared.newBuilder()
            .connectionPool(importPool)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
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

    // ---------- 识图 ----------

    // 识图接口配好了才算开着
    suspend fun canRecognize(): Boolean = recognizer.config() != null

    // 「导入时识图」开关
    val recognizeOnImport: Flow<Boolean> get() = prefs.recognizeOnImport

    suspend fun setRecognizeOnImport(on: Boolean) = prefs.setRecognizeOnImport(on)

    // 发给角色的表情包：还没识别过的这时候才识别，结果记回表情包库，下次不用再认
    suspend fun describeSent(filePath: String?, name: String) {
        val sticker = dao.findSent(filePath, name) ?: return
        if (sticker.description.isEmpty() && describe(sticker)) StickerRevision.bump()
    }

    // 长按「重新识别」用：退出面板也继续跑
    fun recognizeLater(sticker: StickerEntity) {
        importScope.launch {
            if (describe(sticker)) StickerRevision.bump()
        }
    }

    private suspend fun describe(sticker: StickerEntity): Boolean {
        val text = StickerNames.cleanDescription(recognizer.sticker(pathOf(sticker), sticker.name))
        if (text.isEmpty()) return false
        dao.setDescription(sticker.id, text)
        return true
    }

    // 开关开着时，导入完在后台一张张识别；开关关着或识图接口没配就什么都不做；失败的留空
    private fun recognizeAfterImport(rows: List<StickerEntity>) {
        val pending = rows.filter { it.description.isEmpty() }
        if (pending.isEmpty()) return
        importScope.launch {
            if (!recognizeOnImport.first() || !canRecognize()) return@launch
            val gate = Semaphore(2)
            val count = AtomicInteger(0)
            coroutineScope {
                pending.forEach { sticker ->
                    launch {
                        gate.withPermit {
                            if (describe(sticker) && count.incrementAndGet() % 10 == 0) StickerRevision.bump()
                        }
                    }
                }
            }
            StickerRevision.bump()
        }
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

    // 存一张图。名字全库不重复，重名自动在后面加序号；不是图片返回空。
    // notify 为假时不通知界面刷新（批量导入用，避免每存一张界面就重读一遍全库）；nameHint 记着每个名字上次用到的序号，不用每次从 1 试
    suspend fun addImage(
        bytes: ByteArray,
        wantedName: String,
        description: String,
        groupId: Long,
        sourceKey: String,
        createdAt: Long = System.currentTimeMillis(),
        notify: Boolean = true,
        nameHint: ConcurrentHashMap<String, Int>? = null,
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
        var n = nameHint?.get(base) ?: 1
        var tries = 0
        while (tries < 5000) {
            val name = if (n <= 1) base else base + n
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
                nameHint?.put(base, n + 1)
                if (notify) StickerRevision.bump()
                return@withContext row.copy(id = id)
            }
            n = if (n <= 1) 2 else n + 1
            tries++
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

    // 删表情包。删完以后，哪个分组里的表情包被删光了，这个分组也一起删掉
    suspend fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        val touchedGroups = HashSet<Long>()
        for (chunk in ids.chunked(500)) {
            touchedGroups.addAll(dao.groupIdsOf(chunk))
            val names = dao.fileNames(chunk)
            dao.delete(chunk)
            withContext(Dispatchers.IO) {
                names.forEach { runCatching { File(dir(), it).delete() } }
            }
        }
        for (groupId in touchedGroups) {
            if (dao.countInGroup(groupId) == 0) dao.deleteGroup(groupId)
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

    private enum class Outcome { OK, RETRY, DEAD }

    // fixedGroup 不为空时所有表情包都存进这个分组，为空时按每个表情包自己带的分组名建分组。
    // 第一遍 20 路并发快速跑：连不上的很快放弃，同一个网站连续连不上就先跳过它；404 这种确定没有的不再试。
    // 第二遍只补第一遍里「可能是一时没下成」的，4 路并发、有耐心地多试几种，整遍最多花 20 秒，到点就收工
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
        val addedRows = ConcurrentLinkedQueue<StickerEntity>()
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

        val nameHint = ConcurrentHashMap<String, Int>()
        val base = System.currentTimeMillis()
        val retryQueue = ConcurrentLinkedQueue<Pair<Int, StickerFileParser.Entry>>()
        val hostDowns = ConcurrentHashMap<String, AtomicInteger>()
        val lastRefresh = AtomicLong(0L)

        // 界面最多一秒半刷新一次，别每存几张就让后面的页面把全库重读一遍
        fun refreshSoon() {
            val now = System.currentTimeMillis()
            val prev = lastRefresh.get()
            if (now - prev >= 1500 && lastRefresh.compareAndSet(prev, now)) StickerRevision.bump()
        }

        // 下载（或直接拿内嵌图）并存一张
        suspend fun handle(index: Int, entry: StickerFileParser.Entry, quick: Boolean): Outcome {
            val bytes: ByteArray = entry.bytes ?: run {
                val url = entry.url ?: return Outcome.DEAD
                val host = runCatching { url.toHttpUrl().host }.getOrNull()
                if (quick && host != null && (hostDowns[host]?.get() ?: 0) >= HOST_DOWN_LIMIT) return Outcome.RETRY
                val got = download(url, quick)
                if (host != null) {
                    if (got.bytes != null) {
                        hostDowns[host]?.set(0)
                    } else if (got.down) {
                        hostDowns.getOrPut(host) { AtomicInteger(0) }.incrementAndGet()
                    }
                }
                got.bytes ?: return if (got.gone) Outcome.DEAD else Outcome.RETRY
            }
            val row = addImage(
                bytes = bytes,
                wantedName = entry.name,
                description = entry.description,
                groupId = fixedGroup ?: groupFor(entry.group),
                sourceKey = entry.key,
                createdAt = base + index,
                notify = false,
                nameHint = nameHint,
            ) ?: return Outcome.DEAD
            if (row.id <= 0) return Outcome.DEAD
            addedRows.add(row)
            added.incrementAndGet()
            refreshSoon()
            return Outcome.OK
        }

        var cancelled = false
        try {
            val gate = Semaphore(QUICK_PARALLEL)
            coroutineScope {
                todo.forEachIndexed { index, entry ->
                    launch {
                        gate.withPermit {
                            when (handle(index, entry, true)) {
                                Outcome.OK -> {}
                                Outcome.RETRY -> {
                                    failed.incrementAndGet()
                                    retryQueue.add(index to entry)
                                }
                                Outcome.DEAD -> failed.incrementAndGet()
                            }
                            done.incrementAndGet()
                            publish()
                        }
                    }
                }
            }
            if (retryQueue.isNotEmpty()) {
                withTimeoutOrNull(RETRY_BUDGET_MS) {
                    val retryGate = Semaphore(RETRY_PARALLEL)
                    coroutineScope {
                        retryQueue.forEach { (index, entry) ->
                            launch {
                                retryGate.withPermit {
                                    if (handle(index, entry, false) == Outcome.OK) {
                                        failed.decrementAndGet()
                                        publish()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        StickerRevision.bump()
        importMutable.value = StickerImportState.Finished(added.get(), existed, failed.get(), cancelled)
        if (!cancelled) recognizeAfterImport(addedRows.toList())
    }

    private sealed interface Fetch {
        class Ok(val bytes: ByteArray) : Fetch
        // 确定没有（404、太大、这种写法安卓不让连）：不用再试
        object Gone : Fetch
        // 对方不给图、下回来不是图片：换个写法可能行
        object Failed : Fetch
        // 连不上、超时：整个网站可能都不通
        object Down : Fetch
    }

    private class Downloaded(val bytes: ByteArray?, val gone: Boolean, val down: Boolean)

    // 下载一张图。依次试：把 http 升成 https（安卓默认不让走 http）、原网址带来源页头、原网址不带来源页头（有些图床防盗链）；
    // 下回来不是图片（比如防盗链页面）算失败、换下一种。
    // 快速模式只跑一轮，连不上就立刻放弃；补跑模式失败后歇半秒再试第一种
    private suspend fun download(url: String, quick: Boolean): Downloaded = withContext(Dispatchers.IO) {
        val origin = runCatching { url.toHttpUrl().let { it.scheme + "://" + it.host + "/" } }.getOrNull()
        val variants = ArrayList<Pair<String, String?>>()
        if (url.startsWith("http://", ignoreCase = true)) {
            variants.add(("https://" + url.substring(7)) to origin?.replaceFirst("http://", "https://"))
        }
        variants.add(url to origin)
        variants.add(url to null)
        val http = if (quick) quickClient else client
        val rounds = if (quick) 1 else 2
        var down = false
        for (round in 0 until rounds) {
            var allGone = true
            variantLoop@ for ((index, variant) in variants.withIndex()) {
                if (round == 1 && index > 0) break
                ensureActive()
                when (val result = fetch(http, variant.first, variant.second)) {
                    is Fetch.Ok -> return@withContext Downloaded(result.bytes, gone = false, down = false)
                    Fetch.Gone -> {}
                    Fetch.Failed -> allGone = false
                    Fetch.Down -> {
                        allGone = false
                        down = true
                        break@variantLoop
                    }
                }
            }
            if (allGone) return@withContext Downloaded(null, gone = true, down = false)
            if (round < rounds - 1) delay(500)
        }
        Downloaded(null, gone = false, down = down)
    }

    private suspend fun fetch(http: OkHttpClient, url: String, referer: String?): Fetch {
        val job = coroutineContext[Job]
        var handle: DisposableHandle? = null
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "image/*,*/*;q=0.8")
            if (referer != null) builder.header("Referer", referer)
            val call = http.newCall(builder.build())
            handle = job?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }
            call.execute().use { response ->
                val body = response.body
                when {
                    response.code == 404 || response.code == 410 -> Fetch.Gone
                    !response.isSuccessful || body == null -> Fetch.Failed
                    body.contentLength() > MAX_DOWNLOAD -> Fetch.Gone
                    else -> {
                        val bytes = body.bytes()
                        if (bytes.isEmpty() || bytes.size > MAX_DOWNLOAD || StickerBytes.extension(bytes) == null) {
                            Fetch.Failed
                        } else {
                            Fetch.Ok(bytes)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnknownServiceException) {
            Fetch.Gone
        } catch (e: IOException) {
            Fetch.Down
        } catch (e: Exception) {
            Fetch.Failed
        } finally {
            handle?.dispose()
        }
    }

    private companion object {
        const val MAX_DOWNLOAD = 15L * 1024 * 1024
        const val QUICK_PARALLEL = 20
        const val RETRY_PARALLEL = 4
        const val RETRY_BUDGET_MS = 20_000L
        const val HOST_DOWN_LIMIT = 4
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
