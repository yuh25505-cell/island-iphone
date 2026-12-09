package com.island.phone.data.db.worldbook

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.island.phone.data.db.preset.PresetLimits

// 世界书、条目的存取。
// 删除、复制、拖动都在同一个事务里把相关的表一起处理。
// 排序值用间隔很大的整数：拖动时只改被拖的那一条，两条之间放不下了才把整本书重新编号。
@Dao
abstract class WorldbookDao {

    // ---------- 世界书 ----------

    @Insert
    abstract suspend fun insertBook(book: WorldbookEntity): Long

    @Update
    abstract suspend fun updateBook(book: WorldbookEntity)

    @Query("SELECT * FROM worldbooks WHERE id = :id")
    abstract suspend fun bookById(id: Long): WorldbookEntity?

    @Query("SELECT * FROM worldbooks ORDER BY updatedAt DESC, id DESC")
    abstract suspend fun allBooks(): List<WorldbookEntity>

    @Query("SELECT COUNT(*) FROM worldbooks")
    abstract suspend fun countBooks(): Int

    @Query("UPDATE worldbooks SET updatedAt = :now WHERE id = :id")
    abstract suspend fun touchBook(id: Long, now: Long)

    @Query("DELETE FROM worldbooks WHERE id = :id")
    protected abstract suspend fun deleteBookRow(id: Long)

    @Query("DELETE FROM worldbook_entries WHERE worldbookId = :bookId")
    protected abstract suspend fun deleteEntriesOfBook(bookId: Long)

    // 这本书挂在所有场景、所有角色下的挂载（挂载表在 data/db/preset/，和 PresetDao.deleteMountsOfWorldbook 做的是同一件事）
    @Query("DELETE FROM worldbook_mounts WHERE worldbookId = :bookId")
    protected abstract suspend fun deleteMountsOfBook(bookId: Long)

    // 删除一本世界书：条目、它在所有场景和角色下的挂载一起删
    @Transaction
    open suspend fun deleteBook(id: Long) {
        deleteEntriesOfBook(id)
        deleteMountsOfBook(id)
        deleteBookRow(id)
    }

    @Query(
        "INSERT INTO worldbook_entries (worldbookId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, createdAt, updatedAt, injectOrder, slot) " +
            "SELECT :newBookId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, :now, :now, injectOrder, slot " +
            "FROM worldbook_entries WHERE worldbookId = :sourceBookId",
    )
    protected abstract suspend fun copyEntriesOfBook(sourceBookId: Long, newBookId: Long, now: Long)

    // 复制一本世界书：条目复制，挂载不复制（挂载是按场景和角色配的）。条目在数据库里直接复制，不读进内存
    @Transaction
    open suspend fun copyBook(sourceId: Long, newName: String, now: Long): Long? {
        val source = bookById(sourceId) ?: return null
        val newId = insertBook(source.copy(id = 0, name = newName, createdAt = now, updatedAt = now))
        copyEntriesOfBook(sourceId, newId, now)
        return newId
    }

    // ---------- 条目 ----------

    @Insert
    abstract suspend fun insertEntry(entry: WorldbookEntryEntity): Long

    @Update
    abstract suspend fun updateEntry(entry: WorldbookEntryEntity)

    @Query("SELECT * FROM worldbook_entries WHERE id = :id")
    abstract suspend fun entryById(id: Long): WorldbookEntryEntity?

    @Query("SELECT COUNT(*) FROM worldbook_entries WHERE worldbookId = :bookId")
    abstract suspend fun countEntries(bookId: Long): Int

    // 整本书的条目，按列表里的顺序。
    // 注入数字的排序不在这里做，在世界书读取模块里按位置分开、跨书一起排
    @Query("SELECT * FROM worldbook_entries WHERE worldbookId = :bookId ORDER BY sortOrder ASC, id ASC")
    abstract suspend fun entriesInReadingOrder(bookId: Long): List<WorldbookEntryEntity>

    // 同样的顺序，分页读取（条目很多时不卡）
    @Query("SELECT * FROM worldbook_entries WHERE worldbookId = :bookId ORDER BY sortOrder ASC, id ASC LIMIT :limit OFFSET :offset")
    abstract suspend fun entriesPage(bookId: Long, limit: Int, offset: Int): List<WorldbookEntryEntity>

    // 搜索标题和正文（普通模糊查找，世界书的条目量级不需要全文索引）
    @Query(
        "SELECT * FROM worldbook_entries " +
            "WHERE worldbookId = :bookId AND (title LIKE '%' || :keyword || '%' OR body LIKE '%' || :keyword || '%') " +
            "ORDER BY sortOrder ASC, id ASC LIMIT :limit",
    )
    abstract suspend fun searchEntries(bookId: Long, keyword: String, limit: Int): List<WorldbookEntryEntity>

    @Query("SELECT id, sortOrder FROM worldbook_entries WHERE worldbookId = :bookId ORDER BY sortOrder ASC, id ASC")
    protected abstract suspend fun orderOfEntries(bookId: Long): List<WorldbookOrder>

    @Query("SELECT MAX(sortOrder) FROM worldbook_entries WHERE worldbookId = :bookId")
    protected abstract suspend fun maxEntrySort(bookId: Long): Long?

    @Query("UPDATE worldbook_entries SET sortOrder = :sortOrder WHERE id = :id")
    protected abstract suspend fun setEntrySortOrder(id: Long, sortOrder: Long)

    @Query("UPDATE worldbook_entries SET sortOrder = :sortOrder, updatedAt = :now WHERE id = :id")
    protected abstract suspend fun placeEntry(id: Long, sortOrder: Long, now: Long)

    @Query("DELETE FROM worldbook_entries WHERE id = :id")
    abstract suspend fun deleteEntry(id: Long)

    // 新增一个条目，放在这本书所有条目的最后
    @Transaction
    open suspend fun appendEntry(entry: WorldbookEntryEntity): Long {
        val max = maxEntrySort(entry.worldbookId)
        return insertEntry(entry.copy(id = 0, sortOrder = (max ?: 0L) + PresetLimits.SORT_GAP))
    }

    // 拖动条目：newIndex 是拿掉这个条目之后，它应该排在第几个（从 0 开始），超出就放最后。
    // 只改被拖的那一条；两条之间放不下了，才把整本书的条目重新编号
    @Transaction
    open suspend fun moveEntry(entryId: Long, newIndex: Int, now: Long) {
        val entry = entryById(entryId) ?: return
        val others = orderOfEntries(entry.worldbookId).filter { it.id != entryId }
        val index = newIndex.coerceIn(0, others.size)
        val value = sortValueAt(others.map { it.sortOrder }, index)
        if (value != null) {
            placeEntry(entryId, value, now)
            return
        }
        val ids = others.map { it.id }.toMutableList()
        ids.add(index, entryId)
        ids.forEachIndexed { i, id ->
            val next = (i + 1) * PresetLimits.SORT_GAP
            if (id == entryId) placeEntry(id, next, now) else setEntrySortOrder(id, next)
        }
    }

    // ---------- 角色、群聊被删除时的清理 ----------

    @Query("SELECT * FROM worldbook_entries WHERE scope = :scope AND bindIds LIKE '%' || :idText || '%'")
    protected abstract suspend fun candidatesBoundTo(scope: Int, idText: String): List<WorldbookEntryEntity>

    // 一个角色（或群聊）被删除：条目里绑定了它的，把它从绑定列表里去掉。
    // 去掉后列表空了的，条目自动停用，不会变成全局，避免只给某个角色看的私人设定意外变成所有角色都读到。返回改了几个条目
    @Transaction
    open suspend fun unbindOwner(scope: Int, ownerId: Long, now: Long): Int {
        var changed = 0
        candidatesBoundTo(scope, ownerId.toString()).forEach { entry ->
            val ids = WorldbookIdList.parse(entry.bindIds)
            if (ownerId in ids) {
                val rest = ids.filter { it != ownerId }
                updateEntry(
                    entry.copy(
                        bindIds = WorldbookIdList.format(rest),
                        enabled = if (rest.isEmpty()) false else entry.enabled,
                        updatedAt = now,
                    ),
                )
                changed++
            }
        }
        return changed
    }
}

// 在一排已经排好的排序值里，算出放在第 index 个位置的新排序值；两条之间已经没有空位了返回空，由调用方整体重新编号
internal fun sortValueAt(others: List<Long>, index: Int): Long? {
    val gap = PresetLimits.SORT_GAP
    val prev: Long? = if (index > 0) others[index - 1] else null
    val next: Long? = if (index < others.size) others[index] else null
    if (prev == null && next == null) return gap
    if (prev == null) return next!! - gap
    if (next == null) return prev + gap
    return if (next - prev >= 2) prev + (next - prev) / 2 else null
}
