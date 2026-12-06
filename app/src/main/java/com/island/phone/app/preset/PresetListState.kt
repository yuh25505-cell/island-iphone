package com.island.phone.app.preset

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.preset.PresetDao
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.PresetDeleteResult
import com.island.phone.data.preset.PresetRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.cancellation.CancellationException

// 预设 App 首页上显示哪些场景：只显示已经做好官方预设的场景，其余 App 开工时各自补一行就会出现
object PresetScenes {
    val listed: List<String> = listOf(
        PresetScene.CHAT,
        PresetScene.MEET,
        PresetScene.DREAM,
        PresetScene.MEMORY_SUMMARY,
    )

    fun label(scene: String): String = when (scene) {
        PresetScene.CHAT -> "聊天"
        PresetScene.MEET -> "相遇"
        PresetScene.DREAM -> "栖迟"
        PresetScene.MEMORY_SUMMARY -> "记忆总结工具"
        else -> scene
    }
}

// 其他页面改了预设以后加一，首页看到数字变了就重新读一遍
object PresetRevision {
    val value = mutableIntStateOf(0)

    fun bump() {
        value.intValue = value.intValue + 1
    }
}

// 首页一张卡片要用的数据：一套预设加它的条目数
data class PresetCardData(
    val profile: PresetProfileEntity,
    val itemCount: Int,
)

// 预设首页的状态：读列表、复制、导出、导入、设为使用中、恢复默认、删除。
// 导入可以随时取消，取消时整批一套都不留（读写层里整批在同一个事务里）
class PresetListState(
    private val repo: PresetRepository,
    private val dao: PresetDao,
    private val scope: CoroutineScope,
) {
    var cards by mutableStateOf<List<PresetCardData>>(emptyList())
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

    // 点了「导出」之后，等文件选好再写，这里记着导出的是哪一套
    var exportId by mutableStateOf<Long?>(null)

    private var importJob: Job? = null

    // 读列表。「记忆总结工具」先把每一套里缺的官方条目补齐（旧预设迁移出来的没有聊天总结这一组），卡片上的条目数才对
    fun reload() {
        scope.launch {
            repo.addMissingOfficialItemsOfScene(PresetScene.MEMORY_SUMMARY)
            val profiles = repo.profiles().filter { it.scene in PresetScenes.listed }
            val sorted = profiles.sortedWith(
                compareBy<PresetProfileEntity>(
                    { PresetScenes.listed.indexOf(it.scene) },
                    { !it.official },
                    { it.id },
                ),
            )
            cards = sorted.map { PresetCardData(it, dao.countItems(it.id)) }
            loaded = true
        }
    }

    fun say(text: String) {
        toastText = text
        toastOn = true
    }

    fun copy(id: Long) {
        scope.launch {
            val newId = repo.copy(id)
            say(if (newId != null) "已复制" else "复制失败")
            reload()
        }
    }

    fun setInUse(id: Long) {
        scope.launch {
            repo.setInUse(id)
            say("已设为使用中")
            reload()
        }
    }

    fun restoreDefaults(id: Long) {
        scope.launch {
            val ok = repo.restoreProfileDefaults(id)
            say(if (ok) "已恢复默认" else "恢复失败")
            reload()
        }
    }

    fun delete(id: Long) {
        scope.launch {
            when (repo.delete(id)) {
                PresetDeleteResult.DELETED -> say("已删除")
                PresetDeleteResult.OFFICIAL -> say("官方预设不能删除")
                PresetDeleteResult.NOT_FOUND -> say("删除失败")
            }
            reload()
        }
    }

    // 新建一套：这个场景里有官方的（没有就第一套），就以它为底复制一份再改名；这个场景还没有任何预设，就建一套空的
    fun create(scene: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            val list = repo.profilesOfScene(scene)
            val base = list.firstOrNull { it.official } ?: list.firstOrNull()
            val newId = if (base != null) {
                repo.copy(base.id)?.also { repo.rename(it, trimmed) }
            } else {
                repo.create(scene, trimmed)
            }
            say(if (newId != null) "已新建" else "新建失败")
            reload()
        }
    }

    // 把选好的文件位置写上导出的内容
    fun writeExport(context: Context, uri: Uri, id: Long) {
        scope.launch {
            val text = repo.export(id)
            val ok = text != null && withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: error("cannot open")
                    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            say(if (ok) "已导出" else "导出失败")
        }
    }

    // 导入：边读边报进度，读完再整批写入；随时可以取消，取消后一套都不留
    fun startImport(context: Context, uri: Uri) {
        if (importing) return
        importJob = scope.launch {
            importing = true
            importPercent = 0
            try {
                val raw = readText(context, uri)
                val count = repo.importFrom(raw)
                if (count == null) {
                    importFailed = true
                } else {
                    say("已导入 $count 套预设")
                }
            } catch (e: CancellationException) {
                say("已取消导入")
                throw e
            } catch (e: Exception) {
                importFailed = true
            } finally {
                importing = false
                importJob = null
                reload()
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    private suspend fun readText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val total = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        val input = resolver.openInputStream(uri) ?: error("cannot open")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                ensureActive()
                val n = stream.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                done += n
                if (total > 0) importPercent = ((done * 100) / total).toInt().coerceIn(0, 100)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }
}
