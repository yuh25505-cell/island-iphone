package com.island.phone.data.db.worldbook

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.island.phone.data.db.preset.PresetLimits

// 世界书、分类、条目的存取。
// 删除、复制、拖动、删分类都在同一个事务里把相关的表一起处理。
// 排序值用间隔很大的整数：拖动时只改被拖的那一条，两条之间放不下了才把这一组重新编号。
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

    @Query("DELETE FROM worldbook_categories WHERE worldbookId = :bookId")
    protected abstract suspend fun deleteCategoriesOfBook(bookId: Long)

    @Query("DELETE FROM worldbook_entries WHERE worldbookId = :bookId")
    protected abstract suspend fun deleteEntriesOfBook(bookId: Long)

    // 这本书挂在所有场景、所有角色下的挂载（挂载表在 data/db/preset/，和 PresetDao.deleteMountsOfWorldbook 做的是同一件事）
    @Query("DELETE FROM worldbook_mounts WHERE worldbookId = :bookId")
    protected abstract suspend fun deleteMountsOfBook(bookId: Long)

    // 删除一本世界书：分类、条目、它在所有场景和角色下的挂载一起删
    @Transaction
    open suspend fun deleteBook(id: Long) {
        deleteEntriesOfBook(id)
        deleteCategoriesOfBook(id)
        deleteMountsOfBook(id)
        deleteBookRow(id)
    }

    @Query(
        "INSERT INTO worldbook_entries (worldbookId, categoryId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, createdAt, updatedAt, injectOrder) " +
            "SELECT :newBookId, :newCategoryId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, :now, :now, injectOrder " +
            "FROM worldbook_entries WHERE worldbookId = :sourceBookId AND categoryId = :oldCategoryId",
    )
    protected abstract suspend fun copyEntriesOfCategory(
        sourceBookId: Long,
        oldCategoryId: Long,
        newBookId: Long,
        newCategoryId: Long,
        now: Long,
    )

    @Query(
        "INSERT INTO worldbook_entries (worldbookId, categoryId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, createdAt, updatedAt, injectOrder) " +
            "SELECT :newBookId, NULL, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, :now, :now, injectOrder " +
            "FROM worldbook_entries WHERE worldbookId = :sourceBookId AND categoryId IS NULL",
    )
    protected abstract suspend fun copyUncategorizedEntries(sourceBookId: Long, newBookId: Long, now: Long)

    // 复制一本世界书：分类和条目都复制，挂载不复制（挂载是按场景和角色配的）。条目一批一批在数据库里直接复制，不读进内存
    @Transaction
    open suspend fun copyBook(sourceId: Long, newName: String, now: Long): Long? {
        val source = bookById(sourceId) ?: return null
        val newId = insertBook(source.copy(id = 0, name = newName, createdAt = now, updatedAt = now))
        categoriesOf(sourceId).forEach { category ->
            val newCategoryId = insertCategory(category.copy(id = 0, worldbookId = newId))
            copyEntriesOfCategory(sourceId, category.id, newId, newCategoryId, now)
        }
        copyUncategorizedEntries(sourceId, newId, now)
        return newId
    }

    // ---------- 分类 ----------

    @Insert
    abstract suspend fun insertCategory(category: WorldbookCategoryEntity): Long

    @Query("SELECT * FROM worldbook_categories WHERE id = :id")
    abstract suspend fun categoryById(id: Long): WorldbookCategoryEntity?

    @Query("SELECT * FROM worldbook_categories WHERE worldbookId = :bookId ORDER BY sortOrder ASC, id ASC")
    abstract suspend fun categoriesOf(bookId: Long): List<WorldbookCategoryEntity>

    @Query("UPDATE worldbook_categories SET name = :name WHERE id = :id")
    abstract suspend fun renameCategory(id: Long, name: String)

    @Query("SELECT id, sortOrder FROM worldbook_categories WHERE worldbookId = :bookId ORDER BY sortOrder ASC, id ASC")
    protected abstract suspend fun orderOfCategories(bookId: Long): List<WorldbookOrder>

    @Query("SELECT MAX(sortOrder) FROM worldbook_categories WHERE worldbookId = :bookId")
    protected abstract suspend fun maxCategorySort(bookId: Long): Long?

    @Query("UPDATE worldbook_categories SET sortOrder = :sortOrder WHERE id = :id")
    protected abstract suspend fun setCategorySortOrder(id: Long, sortOrder: Long)

    @Query("DELETE FROM worldbook_categories WHERE id = :id")
    protected abstract suspend fun deleteCategoryRow(id: Long)

    // 新增一个分类，放在这本书所有分类的最后
    @Transaction
    open suspend fun appendCategory(category: WorldbookCategoryEntity): Long {
        val next = (maxCategorySort(category.worldbookId) ?: 0L) + PresetLimits.SORT_GAP
        return insertCategory(category.copy(id = 0, sortOrder = next))
    }

    // 拖动分类：newIndex 是拿掉这个分类之后，它应该排在第几个（从 0 开始）
    @Transaction
    open suspend fun moveCategory(categoryId: Long, newIndex: Int) {
        val category = categoryById(categoryId) ?: return
        val others = orderOfCategories(category.worldbookId).filter { it.id != categoryId }
        val index = newIndex.coerceIn(0, others.size)
        val value = sortValueAt(others.map { it.sortOrder }, index)
        if (value != null) {
            setCategorySortOrder(categoryId, value)
            return
        }
        val ids = others.map { it.id }.toMutableList()
        ids.add(index, categoryId)
        ids.forEachIndexed { i, id -> setCategorySortOrder(id, (i + 1) * PresetLimits.SORT_GAP) }
    }

    // 删除分类。deleteEntries 为真，分类里的条目一起删；否则条目移到 moveToCategoryId（空表示没分类），排在那里已有条目的后面
    @Transaction
    open suspend fun deleteCategory(categoryId: Long, moveToCategoryId: Long?, deleteEntries: Boolean) {
        val category = categoryById(categoryId) ?: return
        if (deleteEntries) {
            deleteEntriesOfCategory(categoryId)
        } else {
            val target = moveToCategoryId
                ?.takeIf { it != categoryId }
                ?.let { categoryById(it) }
                ?.takeIf { it.worldbookId == category.worldbookId }
                ?.id
            val base = if (target == null) {
                maxSortUncategorized(category.worldbookId)
            } else {
                maxSortInCategory(category.worldbookId, target)
            }
            val offset = (base ?: 0L) - (minSortOfCategory(categoryId) ?: 0L) + PresetLimits.SORT_GAP
            relocateEntries(categoryId, target, offset)
        }
        deleteCategoryRow(categoryId)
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

    @Query("SELECT COUNT(*) FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId = :categoryId")
    abstract suspend fun countEntriesOfCategory(bookId: Long, categoryId: Long): Int

    @Query("SELECT COUNT(*) FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId IS NULL")
    abstract suspend fun countUncategorizedEntries(bookId: Long): Int

    // 按读取顺序的整本书条目：先按分类的顺序，同一个分类里按条目顺序，没分类的排在最后。
    // 注入数字的排序不在这里做，在世界书读取模块里跨书一起排
    @Query(
        "SELECT e.* FROM worldbook_entries e LEFT JOIN worldbook_categories c ON c.id = e.categoryId " +
            "WHERE e.worldbookId = :bookId " +
            "ORDER BY CASE WHEN c.id IS NULL THEN 1 ELSE 0 END ASC, c.sortOrder ASC, e.sortOrder ASC, e.id ASC",
    )
    abstract suspend fun entriesInReadingOrder(bookId: Long): List<WorldbookEntryEntity>

    // 同样的顺序，分页读取（条目很多时不卡）
    @Query(
        "SELECT e.* FROM worldbook_entries e LEFT JOIN worldbook_categories c ON c.id = e.categoryId " +
            "WHERE e.worldbookId = :bookId " +
            "ORDER BY CASE WHEN c.id IS NULL THEN 1 ELSE 0 END ASC, c.sortOrder ASC, e.sortOrder ASC, e.id ASC " +
            "LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun entriesPage(bookId: Long, limit: Int, offset: Int): List<WorldbookEntryEntity>

    // 某个分类里的条目，分页
    @Query(
        "SELECT * FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId = :categoryId " +
            "ORDER BY sortOrder ASC, id ASC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun entriesOfCategoryPage(bookId: Long, categoryId: Long, limit: Int, offset: Int): List<WorldbookEntryEntity>

    // 没分类的条目，分页
    @Query(
        "SELECT * FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId IS NULL " +
            "ORDER BY sortOrder ASC, id ASC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun uncategorizedEntriesPage(bookId: Long, limit: Int, offset: Int): List<WorldbookEntryEntity>

    // 搜索标题和正文（普通模糊查找，世界书的条目量级不需要全文索引）
    @Query(
        "SELECT e.* FROM worldbook_entries e LEFT JOIN worldbook_categories c ON c.id = e.categoryId " +
            "WHERE e.worldbookId = :bookId AND (e.title LIKE '%' || :keyword || '%' OR e.body LIKE '%' || :keyword || '%') " +
            "ORDER BY CASE WHEN c.id IS NULL THEN 1 ELSE 0 END ASC, c.sortOrder ASC, e.sortOrder ASC, e.id ASC " +
            "LIMIT :limit",
    )
    abstract suspend fun searchEntries(bookId: Long, keyword: String, limit: Int): List<WorldbookEntryEntity>

    @Query("SELECT id, sortOrder FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId = :categoryId ORDER BY sortOrder ASC, id ASC")
    protected abstract suspend fun orderInCategory(bookId: Long, categoryId: Long): List<WorldbookOrder>

    @Query("SELECT id, sortOrder FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId IS NULL ORDER BY sortOrder ASC, id ASC")
    protected abstract suspend fun orderUncategorized(bookId: Long): List<WorldbookOrder>

    @Query("SELECT MAX(sortOrder) FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId = :categoryId")
    protected abstract suspend fun maxSortInCategory(bookId: Long, categoryId: Long): Long?

    @Query("SELECT MAX(sortOrder) FROM worldbook_entries WHERE worldbookId = :bookId AND categoryId IS NULL")
    protected abstract suspend fun maxSortUncategorized(bookId: Long): Long?

    @Query("SELECT MIN(sortOrder) FROM worldbook_entries WHERE categoryId = :categoryId")
    protected abstract suspend fun minSortOfCategory(categoryId: Long): Long?

    @Query("UPDATE worldbook_entries SET sortOrder = :sortOrder WHERE id = :id")
    protected abstract suspend fun setEntrySortOrder(id: Long, sortOrder: Long)

    @Query("UPDATE worldbook_entries SET categoryId = :categoryId, sortOrder = :sortOrder, updatedAt = :now WHERE id = :id")
    protected abstract suspend fun placeEntry(id: Long, categoryId: Long?, sortOrder: Long, now: Long)

    @Query("UPDATE worldbook_entries SET categoryId = :toCategoryId, sortOrder = sortOrder + :offset WHERE categoryId = :fromCategoryId")
    protected abstract suspend fun relocateEntries(fromCategoryId: Long, toCategoryId: Long?, offset: Long)

    @Query("DELETE FROM worldbook_entries WHERE categoryId = :categoryId")
    protected abstract suspend fun deleteEntriesOfCategory(categoryId: Long)

    @Query("DELETE FROM worldbook_entries WHERE id = :id")
    abstract suspend fun deleteEntry(id: Long)

    // 新增一个条目，放在它所属分类（或没分类）的最后
    @Transaction
    open suspend fun appendEntry(entry: WorldbookEntryEntity): Long {
        val categoryId = entry.categoryId
        val max = if (categoryId == null) {
            maxSortUncategorized(entry.worldbookId)
        } else {
            maxSortInCategory(entry.worldbookId, categoryId)
        }
        return insertEntry(entry.copy(id = 0, sortOrder = (max ?: 0L) + PresetLimits.SORT_GAP))
    }

    // 把条目放到某个分类（空表示没分类）的新位置。newIndex 是拿掉这个条目之后，它应该排在第几个（从 0 开始），超出就放最后。
    // 只改被拖的那一条；两条之间放不下了，才把目标分类里的条目重新编号
    @Transaction
    open suspend fun moveEntry(entryId: Long, categoryId: Long?, newIndex: Int, now: Long) {
        val entry = entryById(entryId) ?: return
        val all = if (categoryId == null) {
            orderUncategorized(entry.worldbookId)
        } else {
            orderInCategory(entry.worldbookId, categoryId)
        }
        val others = all.filter { it.id != entryId }
        val index = newIndex.coerceIn(0, others.size)
        val value = sortValueAt(others.map { it.sortOrder }, index)
        if (value != null) {
            placeEntry(entryId, categoryId, value, now)
            return
        }
        placeEntry(entryId, categoryId, entry.sortOrder, now)
        val ids = others.map { it.id }.toMutableList()
        ids.add(index, entryId)
        ids.forEachIndexed { i, id -> setEntrySortOrder(id, (i + 1) * PresetLimits.SORT_GAP) }
    }

    // 保存编辑后的条目。分类换了，条目放到新分类的最后；没换，排序位置不动
    @Transaction
    open suspend fun saveEntry(entry: WorldbookEntryEntity, newCategoryId: Long?, now: Long) {
        val old = entryById(entry.id) ?: return
        updateEntry(entry.copy(categoryId = old.categoryId, sortOrder = old.sortOrder, worldbookId = old.worldbookId))
        if (newCategoryId != old.categoryId) moveEntry(entry.id, newCategoryId, Int.MAX_VALUE, now)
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
