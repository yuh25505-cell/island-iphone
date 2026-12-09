package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SkipReason
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import com.island.phone.data.worldbook.WorldbookSceneRules

// 世界书读取要用到的资料入口。模块只认这个接口，不直接碰数据库
interface WorldbookSource {
    // 挂载不再分位置，slot 一律传 WorldbookSceneRules.MOUNT_SLOT
    suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int): List<WorldbookMountEntity>

    suspend fun book(id: Long): WorldbookEntity?

    // 整本书的条目，已按条目在书里的顺序排好
    suspend fun entries(bookId: Long): List<WorldbookEntryEntity>
}

object NoWorldbookSource : WorldbookSource {
    override suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int) =
        emptyList<WorldbookMountEntity>()

    override suspend fun book(id: Long): WorldbookEntity? = null

    override suspend fun entries(bookId: Long) = emptyList<WorldbookEntryEntity>()
}

class DbWorldbookSource(private val db: IslandDatabase) : WorldbookSource {
    override suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int) =
        db.presetDao().mountsOfSlot(scene, ownerType, ownerId, slot)

    override suspend fun book(id: Long): WorldbookEntity? = db.worldbookDao().bookById(id)

    override suspend fun entries(bookId: Long) = db.worldbookDao().entriesInReadingOrder(bookId)
}

// 世界书读取：一个位置一个模块。位置是每个条目自己的设置，挂载只决定「用哪几本书」。顺序固定四步：
// 1. 取出「这个场景的通用挂载」加「在场每个角色自己的挂载」加「我的人设的挂载」，同一本书只留一份
// 2. 只留位置和本模块一致的条目，再按身份范围过滤：全局、读这本书的角色、当前群聊
// 3. 按触发方式过滤：常驻的留下，关键词的看本轮有没有命中
// 4. 只在这个位置里按「注入数字」从大到小排，数字一样的按原来的顺序（挂载顺序 → 条目在书里的顺序）；不同位置互相不比较。没有任何条目整块跳过
// 块里的条目正文原样拼入，不加标题。工具类任务（记忆总结）只读「通用」挂载，且只读位置是「最高」的条目
//
// 多人场景和 NPC：
// - 群聊、相遇多人场景没有单独的群挂载，读的是在场每个角色在这个场景里私下挂的书
// - NPC 只绑了一个角色：一直跟随那个角色
// - NPC 绑了多个角色：只跟随在场的那几个；一个都不在场就读 NPC 自己单独挂的书
// - 没绑任何角色的 NPC：和普通角色一样读自己的挂载
class WorldbookModule(
    override val kind: ContextBlockKind,
    private val slot: Int,
    private val source: WorldbookSource,
    private val recentForKeywords: Int = KEYWORD_RECENT,
) : ContextModule {

    // 一段要拼进去的正文和它的注入数字
    private class Piece(val order: Int, val body: String)

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val tool = ContextScenes.isTool(request.sceneId, request.taskType)
        if (tool && slot != PresetWorldbookSlot.HIGHEST) {
            return listOf(ContextBlock.skipped(kind, SkipReason.NOT_APPLICABLE, "这类任务只读最高位置", SOURCE, env.now))
        }
        val books = collectBooks(request, env, tool)
        if (books.isEmpty()) {
            return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "这个场景没有挂世界书", SOURCE, env.now))
        }
        val keywordText = keywordText(request, env)
        val pieces = ArrayList<Piece>()
        for ((bookId, readers) in books) {
            val book = source.book(bookId) ?: continue
            if (!book.enabled) continue
            for (entry in source.entries(book.id)) {
                if (!entry.enabled) continue
                if (entry.slot != slot) continue
                if (!matchesScope(entry, readers, request.groupId)) continue
                if (!triggered(entry, keywordText)) continue
                val body = entry.body.trim()
                if (body.isNotEmpty()) pieces.add(Piece(entry.injectOrder, body))
            }
        }
        if (pieces.isEmpty()) {
            return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "这个位置没有可读的条目", SOURCE, env.now))
        }
        // 注入数字越大越先读；排序是稳定的，数字一样的保持原来的先后
        val parts = pieces.sortedByDescending { it.order }.map { it.body }
        return listOf(ContextBlock.of(kind, parts.joinToString("\n\n"), SOURCE, env.now))
    }

    private fun present(request: ContextReadRequest): List<Long> =
        request.participantIds.ifEmpty { listOfNotNull(request.characterId) }.distinct()

    // 要读谁的挂载。键是挂载的主人，值是跟着读这些书的人（主人自己和跟随他的 NPC）
    private suspend fun mountOwners(present: List<Long>, env: ContextEnv): Map<Long, Set<Long>> {
        val owners = LinkedHashMap<Long, MutableSet<Long>>()
        for (id in present) {
            val isNpc = env.data.character(id)?.isNpc == true
            val bound = if (isNpc) env.data.boundRoleIds(id) else emptyList()
            val follow = when {
                bound.isEmpty() -> listOf(id)
                bound.size == 1 -> bound
                else -> bound.filter { it in present }.ifEmpty { listOf(id) }
            }
            follow.forEach { owner -> owners.getOrPut(owner) { hashSetOf(owner) }.add(id) }
        }
        return owners
    }

    // 要读的书。通用的在前，角色的按在场顺序，我的人设在后；挂载自己关着的不算；同一本书只留一份
    private suspend fun collectBooks(request: ContextReadRequest, env: ContextEnv, tool: Boolean): Map<Long, Set<Long>> {
        val scene = request.sceneId
        val present = present(request)
        val owners = if (tool) emptyMap() else mountOwners(present, env)
        val picks = LinkedHashMap<Long, MutableSet<Long>>()
        suspend fun take(ownerType: Int, ownerId: Long, readers: Collection<Long>) {
            source.mounts(scene, ownerType, ownerId, WorldbookSceneRules.MOUNT_SLOT).filter { it.enabled }.forEach { mount ->
                picks.getOrPut(mount.worldbookId) { HashSet() }.addAll(readers)
            }
        }
        take(MountOwner.SCENE, 0L, present)
        if (!tool) {
            for ((ownerId, readers) in owners) take(MountOwner.CHARACTER, ownerId, readers)
            request.userPersonaId?.let { take(MountOwner.USER_PERSONA, it, present) }
        }
        return picks
    }

    private fun matchesScope(entry: WorldbookEntryEntity, readers: Set<Long>, groupId: Long?): Boolean =
        when (entry.scope) {
            WorldbookScope.GLOBAL -> true
            WorldbookScope.CHARACTER -> WorldbookIdList.parse(entry.bindIds).any { it in readers }
            WorldbookScope.GROUP -> groupId != null && groupId in WorldbookIdList.parse(entry.bindIds)
            else -> false
        }

    private fun triggered(entry: WorldbookEntryEntity, text: String): Boolean {
        if (entry.triggerMode != WorldbookTrigger.KEYWORD) return true
        val words = WorldbookKeywords.parse(entry.keywords)
        if (words.isEmpty()) return false
        return words.any { text.contains(it, ignoreCase = true) }
    }

    // 找关键词的范围：本轮用户输入（请求里的检索词）加这个角色最近几条消息。
    // 多人场景不翻任何人的私聊记录
    private suspend fun keywordText(request: ContextReadRequest, env: ContextEnv): String {
        val sb = StringBuilder(request.memoryQuery)
        val charId = request.characterId
        val single = request.groupId == null && present(request).size <= 1
        if (single && charId != null && recentForKeywords > 0) {
            val recent = try {
                env.data.recentMessages(charId, recentForKeywords)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            recent.forEach { sb.append('\n').append(it.content) }
        }
        return sb.toString()
    }

    companion object {
        const val KEYWORD_RECENT = 6
        private const val SOURCE = "世界书"

        fun highest(source: WorldbookSource) =
            WorldbookModule(ContextBlockKind.WORLDBOOK_HIGHEST, PresetWorldbookSlot.HIGHEST, source)

        fun before(source: WorldbookSource) =
            WorldbookModule(ContextBlockKind.WORLDBOOK_BEFORE, PresetWorldbookSlot.BEFORE, source)

        fun middle(source: WorldbookSource) =
            WorldbookModule(ContextBlockKind.WORLDBOOK_MIDDLE, PresetWorldbookSlot.MIDDLE, source)

        fun after(source: WorldbookSource) =
            WorldbookModule(ContextBlockKind.WORLDBOOK_AFTER, PresetWorldbookSlot.AFTER, source)
    }
}
