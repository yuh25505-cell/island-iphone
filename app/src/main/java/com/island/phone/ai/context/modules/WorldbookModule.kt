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

// 世界书读取要用到的资料入口。模块只认这个接口，不直接碰数据库
interface WorldbookSource {
    suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int): List<WorldbookMountEntity>

    suspend fun book(id: Long): WorldbookEntity?

    // 整本书的条目，已按「分类顺序、条目顺序」排好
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

// 世界书读取（P5-4）：一个位置一个模块。顺序固定五步：
// 1. 取出「这个场景的通用挂载」加「在场每个角色自己的挂载」加「我的人设的挂载」，同一本书只留一份
// 2. 按身份范围过滤条目：全局、读这本书的角色、当前群聊；不匹配的丢掉
// 3. 按触发方式过滤：常驻的留下，关键词的看本轮有没有命中
// 4. 按「注入数字」从大到小排，数字越大越先读；数字一样的，还按原来的顺序（世界书在这个位置里的顺序 → 分类顺序 → 条目顺序）。跨书一起比
// 5. 拼成一个块；没有任何条目整块跳过
// 块里的条目正文原样拼入，不加标题。工具类任务（记忆总结）只读「通用」挂载，且只有最高位置
//
// 多人场景和 NPC：
// - 群聊、相遇多人场景没有单独的群挂载，读的是在场每个角色在这个场景里私下挂的书
// - NPC 只绑了一个角色：一直跟随那个角色
// - NPC 绑了多个角色：只跟随在场的那几个；一个都不在场就读 NPC 自己单独挂的书
// - 没绑任何角色的 NPC：和普通角色一样读自己的挂载
// - 在场有两个及以上「读书对象」时，同一本书即使挂在不同位置也只读一次，取最靠前的位置
class WorldbookModule(
    override val kind: ContextBlockKind,
    private val slot: Int,
    private val source: WorldbookSource,
    private val recentForKeywords: Int = KEYWORD_RECENT,
) : ContextModule {

    // 一段要拼进去的正文和它的注入数字
    private class Piece(val order: Int, val body: String)

    // 一本要读的书：最早出现在哪个位置，谁在读它
    private class Pick(val firstSlot: Int) {
        val readers = HashSet<Long>()
    }

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val tool = ContextScenes.isTool(request.sceneId, request.taskType)
        val picks = collectBooks(request, env, tool)
        if (picks.isEmpty()) {
            return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "这个位置没有挂世界书", SOURCE, env.now))
        }
        val keywordText = keywordText(request, env)
        val pieces = ArrayList<Piece>()
        for ((bookId, pick) in picks) {
            val book = source.book(bookId) ?: continue
            if (!book.enabled) continue
            for (entry in source.entries(book.id)) {
                if (!entry.enabled) continue
                if (!matchesScope(entry, pick.readers, request.groupId)) continue
                if (!triggered(entry, keywordText)) continue
                val body = entry.body.trim()
                if (body.isNotEmpty()) pieces.add(Piece(entry.injectOrder, body))
            }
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

    // 这个位置要读的书。通用的在前，角色的按在场顺序，我的人设在后；挂载自己关着的不算
    private suspend fun collectBooks(request: ContextReadRequest, env: ContextEnv, tool: Boolean): Map<Long, Pick> {
        val scene = request.sceneId
        val present = present(request)
        val owners = if (tool) emptyMap() else mountOwners(present, env)
        val slots = if (owners.size > 1) ALL_SLOTS else listOf(slot)
        val picks = LinkedHashMap<Long, Pick>()
        for (s in slots) {
            suspend fun take(ownerType: Int, ownerId: Long, readers: Collection<Long>) {
                source.mounts(scene, ownerType, ownerId, s).filter { it.enabled }.forEach { mount ->
                    picks.getOrPut(mount.worldbookId) { Pick(s) }.readers.addAll(readers)
                }
            }
            take(MountOwner.SCENE, 0L, present)
            if (!tool) {
                for ((ownerId, readers) in owners) take(MountOwner.CHARACTER, ownerId, readers)
                request.userPersonaId?.let { take(MountOwner.USER_PERSONA, it, present) }
            }
        }
        return picks.filterValues { it.firstSlot == slot }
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

        private val ALL_SLOTS = listOf(
            PresetWorldbookSlot.HIGHEST,
            PresetWorldbookSlot.BEFORE,
            PresetWorldbookSlot.MIDDLE,
            PresetWorldbookSlot.AFTER,
        )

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
