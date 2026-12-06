package com.island.phone.data.preset

import androidx.room.withTransaction
import com.island.phone.ai.preset.official.ChatPresetOfficial
import com.island.phone.ai.preset.official.DreamPresetOfficial
import com.island.phone.ai.preset.official.MeetPresetOfficial
import com.island.phone.ai.preset.official.MemorySummaryPresetOfficial
import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray
import java.util.UUID

enum class PresetRenameResult { RENAMED, NAME_EMPTY, NOT_FOUND }

enum class PresetDeleteResult { DELETED, OFFICIAL, NOT_FOUND }

enum class PresetItemResult { OK, NAME_EMPTY, NOT_FOUND }

// 一套预设加它的全部条目（条目已按排序值排好）
data class PresetBundle(
    val profile: PresetProfileEntity,
    val items: List<PresetItemEntity>,
)

// 新增一个自己写的条目。taskLimit 是限定的任务，空表示所有任务都用
data class PresetItemDraft(
    val displayName: String,
    val promptTitle: String = "",
    val body: String = "",
    val taskLimit: List<String> = emptyList(),
)

// 条目编辑弹窗里能改的三样
data class PresetItemEdit(
    val displayName: String,
    val promptTitle: String,
    val body: String,
)

// 现在代码里自带的官方预设。聊天（P4-4）、相遇（P4-5）、栖迟（P4-6）、记忆总结工具（P4-7）都已经是定稿的官方预设；
// 其余场景还是旧版默认预设拆出来的，各 App 做官方预设时再换掉
internal fun builtinOfficialSeed(scene: String): PresetSeed? = when (scene) {
    PresetScene.CHAT -> ChatPresetOfficial.seed()
    PresetScene.MEET -> MeetPresetOfficial.seed()
    PresetScene.DREAM -> DreamPresetOfficial.seed()
    PresetScene.MEMORY_SUMMARY -> MemorySummaryPresetOfficial.seed()
    else -> OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 0L)
        .firstOrNull { it.profile.scene == scene }
}

// 官方条目的定稿编号 → 旧版条目名。旧预设迁移出来的条目用的是条目名，恢复默认时靠它认出来并换成定稿编号
internal fun legacyCodesOf(scene: String): Map<String, String> = when (scene) {
    PresetScene.CHAT -> ChatPresetOfficial.legacyCodes
    PresetScene.MEET -> MeetPresetOfficial.legacyCodes
    PresetScene.DREAM -> DreamPresetOfficial.legacyCodes
    PresetScene.MEMORY_SUMMARY -> MemorySummaryPresetOfficial.legacyCodes
    else -> emptyMap()
}

// 一个条目限定在哪些任务里，空表示所有任务都用。存的是一个 JSON 数组的文字，读不出来就当没有限定
fun presetTaskLimitsOf(item: PresetItemEntity): List<String> {
    val raw = item.taskLimit
    if (raw.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }
    }.getOrDefault(emptyList())
}

// 预设的改动都要刷新「最近修改时间」，并把版本加一
internal suspend fun touchPreset(db: IslandDatabase, presetId: Long, now: Long) {
    val dao = db.presetDao()
    val profile = dao.profileById(presetId) ?: return
    dao.updateProfile(profile.copy(updatedAt = now, version = profile.version + 1))
}

// 预设的读写入口，取代旧的 PromptStore 的职责（旧类先留着，P4-8 再清理）。只管存取，不拼提示词。
// 世界书挂载和预设互不相干：复制、删除预设都不碰挂载。
// 官方预设不能删，只能恢复默认；每个场景同一时间只有一套「使用中」
class PresetRepository(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val officialOf: (String) -> PresetSeed? = { scene -> builtinOfficialSeed(scene) },
) {
    private val dao get() = db.presetDao()

    val history: PresetHistory = PresetHistory(db, clock)

    // ---------- 读 ----------

    suspend fun profiles(): List<PresetProfileEntity> = dao.allProfiles()

    suspend fun profilesOfScene(scene: String): List<PresetProfileEntity> = dao.profilesOfScene(scene)

    suspend fun profile(id: Long): PresetProfileEntity? = dao.profileById(id)

    suspend fun items(presetId: Long): List<PresetItemEntity> = dao.itemsOf(presetId)

    // 这个场景现在使用的预设和它的条目；没有「使用中」的，退而用官方的，再没有就用第一套；一套都没有返回 null
    suspend fun presetFor(scene: String): PresetBundle? {
        val profile = dao.inUseOfScene(scene)
            ?: dao.profilesOfScene(scene).let { list -> list.firstOrNull { it.official } ?: list.firstOrNull() }
            ?: return null
        return PresetBundle(profile, dao.itemsOf(profile.id))
    }

    // ---------- 预设：新建、复制、改名、删除、设为使用中 ----------

    // 新建一套预设。场景里还没有「使用中」的，它自动成为使用中。名字为空或场景为空返回 null
    suspend fun create(scene: String, name: String, items: List<PresetItemEntity> = emptyList()): Long? {
        val trimmed = name.trim()
        if (scene.isBlank() || trimmed.isEmpty()) return null
        val now = clock()
        return db.withTransaction {
            val id = dao.createProfile(
                PresetProfileEntity(scene = scene, name = trimmed, createdAt = now, updatedAt = now),
                items,
            )
            if (dao.inUseOfScene(scene) == null) dao.setInUse(id)
            id
        }
    }

    // 复制：只复制条目，不复制世界书挂载和历史正文；名字是「原名 副本」，重名了往后加数字
    suspend fun copy(sourceId: Long): Long? {
        val source = dao.profileById(sourceId) ?: return null
        val name = freeName(source.scene, source.name + " 副本")
        return dao.copyProfile(sourceId, name, clock())
    }

    suspend fun rename(id: Long, name: String): PresetRenameResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return PresetRenameResult.NAME_EMPTY
        val profile = dao.profileById(id) ?: return PresetRenameResult.NOT_FOUND
        if (profile.name != trimmed) dao.updateProfile(profile.copy(name = trimmed, updatedAt = clock()))
        return PresetRenameResult.RENAMED
    }

    suspend fun setInUse(id: Long) {
        dao.setInUse(id)
    }

    // 官方的不能删；删的是正在使用的，就让这个场景的官方预设（没有就第一套）接着使用。世界书挂载不动
    suspend fun delete(id: Long): PresetDeleteResult = db.withTransaction {
        val profile = dao.profileById(id) ?: return@withTransaction PresetDeleteResult.NOT_FOUND
        if (profile.official) return@withTransaction PresetDeleteResult.OFFICIAL
        dao.deleteProfile(id)
        if (profile.inUse) {
            val rest = dao.profilesOfScene(profile.scene)
            val next = rest.firstOrNull { it.official } ?: rest.firstOrNull()
            if (next != null) dao.setInUse(next.id)
        }
        PresetDeleteResult.DELETED
    }

    // ---------- 条目：新增、编辑、开关、拖动、删除 ----------

    // 新增一个自己写的条目，放在最后。名字为空或预设不存在返回 null
    suspend fun addItem(presetId: Long, draft: PresetItemDraft): Long? {
        val name = draft.displayName.trim()
        if (name.isEmpty()) return null
        if (dao.profileById(presetId) == null) return null
        val tasks = JSONArray()
        draft.taskLimit.map { it.trim() }.filter { it.isNotEmpty() }.forEach { tasks.put(it) }
        val now = clock()
        return db.withTransaction {
            val id = dao.appendItem(
                PresetItemEntity(
                    presetId = presetId,
                    stableCode = "custom_" + UUID.randomUUID().toString().replace("-", "").take(12),
                    displayName = name,
                    promptTitle = draft.promptTitle.trim(),
                    contentSource = if (tasks.length() > 0) PresetItemSource.TASK_TEMPLATE else PresetItemSource.FIXED_TEXT,
                    body = draft.body,
                    sortOrder = 0,
                    itemTag = PresetItemTag.CUSTOM,
                    taskLimit = tasks.toString(),
                    deletable = true,
                ),
            )
            touchPreset(db, presetId, now)
            id
        }
    }

    // 改一个条目。正文改了才存历史、版本加一；世界书位置条目没有正文，只改名字和标题
    suspend fun updateItem(itemId: Long, edit: PresetItemEdit): PresetItemResult {
        val name = edit.displayName.trim()
        if (name.isEmpty()) return PresetItemResult.NAME_EMPTY
        return db.withTransaction {
            val item = dao.itemById(itemId) ?: return@withTransaction PresetItemResult.NOT_FOUND
            val now = clock()
            val newBody = if (item.contentSource == PresetItemSource.WORLDBOOK_SLOT) item.body else edit.body
            val changed = item.copy(displayName = name, promptTitle = edit.promptTitle.trim())
            if (newBody != item.body) {
                dao.updateItemWithHistory(changed.copy(body = newBody, version = item.version + 1), item.body, now)
            } else {
                dao.updateItem(changed)
            }
            touchPreset(db, item.presetId, now)
            PresetItemResult.OK
        }
    }

    suspend fun setEnabled(itemId: Long, enabled: Boolean): Boolean {
        val item = dao.itemById(itemId) ?: return false
        if (item.enabled != enabled) {
            dao.updateItem(item.copy(enabled = enabled))
            touchPreset(db, item.presetId, clock())
        }
        return true
    }

    // 拖动：newIndex 是拿掉这个条目之后它应该排第几个（从 0 开始）。只改被拖的那一条的排序值
    suspend fun move(presetId: Long, itemId: Long, newIndex: Int) {
        db.withTransaction {
            dao.moveItem(presetId, itemId, newIndex)
            touchPreset(db, presetId, clock())
        }
    }

    // 只有自己新增的条目能删，官方条目只能关掉开关
    suspend fun deleteItem(itemId: Long): Boolean {
        val item = dao.itemById(itemId) ?: return false
        if (!item.deletable) return false
        db.withTransaction {
            dao.deleteItem(itemId)
            touchPreset(db, item.presetId, clock())
        }
        return true
    }

    // ---------- 官方条目补齐、总结分组复制 ----------

    // 把这一套预设里缺的官方条目补进来，放在最后；已有的条目（定稿编号或旧条目名认得出的）一条都不动。
    // 返回补了几条。旧预设迁移出来的「记忆总结工具」没有聊天总结这一组，靠它补上
    suspend fun addMissingOfficialItems(presetId: Long): Int = db.withTransaction {
        val profile = dao.profileById(presetId) ?: return@withTransaction 0
        val official = officialOf(profile.scene) ?: return@withTransaction 0
        val current = dao.itemsOf(presetId)
        val have = current.map { it.stableCode }.toSet()
        val legacy = legacyCodesOf(profile.scene)
        val missing = official.items.filter { seed ->
            val code = seed.item.stableCode
            val legacyName = legacy[code]
            code !in have && (legacyName == null || legacyName !in have)
        }
        if (missing.isEmpty()) return@withTransaction 0
        var sort = current.maxOfOrNull { it.sortOrder } ?: 0L
        for (seed in missing) {
            sort += PresetLimits.SORT_GAP
            dao.insertItem(seed.item.copy(id = 0, presetId = presetId, sortOrder = sort, version = 1))
        }
        touchPreset(db, presetId, clock())
        missing.size
    }

    // 给这个场景的每一套预设都补一遍缺的官方条目，返回一共补了几条
    suspend fun addMissingOfficialItemsOfScene(scene: String): Int {
        var total = 0
        for (profile in dao.profilesOfScene(scene)) {
            total += addMissingOfficialItems(profile.id)
        }
        return total
    }

    // 「记忆总结工具」里把一组总结复制给另一组：目标组的官方总结条目换成来源组的正文（原来的正文进历史，可以撤销），
    // 来源组里自己新增的条目复制一份到目标组，之后两边各改各的，不再同步。来源组和目标组任何一边找不到官方条目就什么都不做，返回 false
    suspend fun copyTaskGroup(presetId: Long, fromTask: String, toTask: String): Boolean = db.withTransaction {
        if (fromTask == toTask) return@withTransaction false
        val all = dao.itemsOf(presetId)
        val from = all.filter { presetTaskLimitsOf(it) == listOf(fromTask) }
        val to = all.filter { presetTaskLimitsOf(it) == listOf(toTask) }
        val fromMain = from.firstOrNull { !it.deletable } ?: return@withTransaction false
        val toMain = to.firstOrNull { !it.deletable } ?: return@withTransaction false
        val now = clock()
        writeBody(toMain, fromMain.body, now)
        var sort = all.maxOfOrNull { it.sortOrder } ?: 0L
        val limit = JSONArray().put(toTask).toString()
        for (custom in from.filter { it.deletable }) {
            sort += PresetLimits.SORT_GAP
            dao.insertItem(
                custom.copy(
                    id = 0,
                    stableCode = "custom_" + UUID.randomUUID().toString().replace("-", "").take(12),
                    taskLimit = limit,
                    sortOrder = sort,
                    version = 1,
                ),
            )
        }
        touchPreset(db, presetId, now)
        true
    }

    // ---------- 恢复默认 ----------

    // 恢复一个条目的默认正文，原来的正文进历史可以撤销。没有默认正文的条目（自己新增的、世界书位置条目）返回 false
    suspend fun restoreItemDefault(itemId: Long): Boolean = db.withTransaction {
        val item = dao.itemById(itemId) ?: return@withTransaction false
        if (item.defaultBody.isBlank() || item.contentSource == PresetItemSource.WORLDBOOK_SLOT) {
            return@withTransaction false
        }
        val now = clock()
        writeBody(item, item.defaultBody, now)
        touchPreset(db, item.presetId, now)
        true
    }

    // 恢复整套默认，只影响这一套：官方条目的正文、开关、名字、标题、先后顺序都回到官方的样子（改过的正文进历史可撤销），被删掉的官方条目补回来；
    // 自己新增的条目原样留着，排在官方条目后面。这个场景没有对应的官方预设时，只把有默认正文的条目换回默认正文
    suspend fun restoreProfileDefaults(presetId: Long): Boolean = db.withTransaction {
        val profile = dao.profileById(presetId) ?: return@withTransaction false
        val now = clock()
        val current = dao.itemsOf(presetId)
        val official = officialOf(profile.scene)
        if (official == null) {
            current.forEach { item ->
                if (item.defaultBody.isNotBlank() && item.contentSource != PresetItemSource.WORLDBOOK_SLOT) {
                    writeBody(item, item.defaultBody, now)
                }
            }
            touchPreset(db, presetId, now)
            return@withTransaction true
        }
        val byCode = current.associateBy { it.stableCode }
        val legacy = legacyCodesOf(profile.scene)
        val matched = HashSet<Long>()
        official.items.forEachIndexed { index, seed ->
            val sort = (index + 1).toLong() * PresetLimits.SORT_GAP
            val code = seed.item.stableCode
            // 先按定稿编号找，找不到再按旧条目名找（旧预设迁移出来的条目），找到了顺手换成定稿编号
            val existing = byCode[code] ?: legacy[code]?.let { byCode[it] }
            if (existing == null) {
                dao.insertItem(seed.item.copy(id = 0, presetId = presetId, sortOrder = sort, version = 1))
            } else {
                matched.add(existing.id)
                val body = if (existing.contentSource == PresetItemSource.WORLDBOOK_SLOT) existing.body else seed.item.body
                val restored = existing.copy(
                    stableCode = code,
                    displayName = seed.item.displayName,
                    promptTitle = seed.item.promptTitle,
                    enabled = seed.item.enabled,
                    sortOrder = sort,
                    defaultBody = seed.item.defaultBody,
                )
                if (body != existing.body) {
                    dao.updateItemWithHistory(
                        restored.copy(body = body, version = existing.version + 1),
                        existing.body,
                        now,
                    )
                } else {
                    dao.updateItem(restored)
                }
            }
        }
        val base = official.items.size
        current.filter { it.id !in matched }.forEachIndexed { index, item ->
            dao.updateItem(item.copy(sortOrder = (base + index + 1).toLong() * PresetLimits.SORT_GAP))
        }
        touchPreset(db, presetId, now)
        true
    }

    // ---------- 导出、导入 ----------

    // 导出一套预设成新版文件的文字；预设不存在返回 null
    suspend fun export(presetId: Long): String? {
        val profile = dao.profileById(presetId) ?: return null
        return PresetTransfer.export(listOf(PresetExportEntry(profile, dao.itemsOf(presetId))))
    }

    // 导入新版或旧版预设文件，返回导入了几套；文件不对返回 null，什么都不写。
    // 整批在同一个事务里，中途失败或取消一套都不留。导入的预设不是官方、不在使用中（场景里原来一套都没有的，第一套自动成为使用中）；
    // 重名的往名字后面加数字
    suspend fun importFrom(raw: String): Int? {
        val now = clock()
        val parsed = PresetTransfer.parse(raw, now) ?: return null
        return db.withTransaction {
            val taken = HashMap<String, MutableSet<String>>()
            val seeds = parsed.map { seed ->
                val scene = seed.profile.scene
                val used = taken.getOrPut(scene) { HashSet() }
                val name = freeName(scene, seed.profile.name, used)
                used.add(name)
                seed.copy(profile = seed.profile.copy(name = name))
            }
            db.presetMigrationDao().writeAll(seeds, now)
            seeds.map { it.profile.scene }.distinct().forEach { scene ->
                if (dao.inUseOfScene(scene) == null) {
                    val first = dao.profilesOfScene(scene).firstOrNull()
                    if (first != null) dao.setInUse(first.id)
                }
            }
            seeds.size
        }
    }

    // ---------- 内部 ----------

    private suspend fun writeBody(item: PresetItemEntity, body: String, now: Long) {
        if (item.body == body) return
        dao.updateItemWithHistory(item.copy(body = body, version = item.version + 1), item.body, now)
    }

    // 同一个场景里名字没被占用就原样用，占用了往后加 2、3……。extra 是这一批导入里已经用掉的名字
    private suspend fun freeName(scene: String, base: String, extra: Set<String> = emptySet()): String {
        val used = dao.profilesOfScene(scene).map { it.name }.toSet() + extra
        if (base !in used) return base
        var n = 2
        while ("$base $n" in used) n++
        return "$base $n"
    }
}
