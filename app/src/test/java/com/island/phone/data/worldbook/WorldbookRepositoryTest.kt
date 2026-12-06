package com.island.phone.data.worldbook

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.island.phone.data.character.CharacterCleanups
import com.island.phone.data.character.CharacterDeleteRegistry
import com.island.phone.data.character.CharacterDraft
import com.island.phone.data.character.CharacterRepository
import com.island.phone.data.character.PersonaDraft
import com.island.phone.data.character.PersonaRepository
import com.island.phone.data.character.SaveResult
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldbookRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: IslandDatabase
    private lateinit var repo: WorldbookRepository
    private lateinit var characters: CharacterRepository
    private lateinit var personas: PersonaRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, IslandDatabase::class.java).allowMainThreadQueries().build()
        repo = WorldbookRepository(db)
        val registry = CharacterDeleteRegistry().also { CharacterCleanups.registerBuiltIn(it, db) }
        characters = CharacterRepository(db, registry)
        personas = PersonaRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun savedId(result: SaveResult): Long = (result as SaveResult.Saved).id

    private fun titles(list: List<com.island.phone.data.db.worldbook.WorldbookEntryEntity>): List<String> =
        list.map { it.title }

    @Test
    fun blankNamesAndTitlesAreRejected() = runBlocking {
        assertNull(repo.createBook("   "))
        val book = repo.createBook("  魔法学院  ")!!
        assertEquals("魔法学院", repo.book(book)!!.name)
        assertNull(repo.addEntry(book, WorldbookEntryDraft(title = "  ")))
        assertNull(repo.addCategory(book, ""))
        assertNull(repo.addEntry(9999, WorldbookEntryDraft(title = "没有这本书")))
        assertFalse(repo.renameBook(book, " "))
    }

    @Test
    fun entriesAreReadByCategoryOrderThenEntryOrderWithUncategorizedLast() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        val people = repo.addCategory(book, "人物")!!
        repo.addEntry(book, WorldbookEntryDraft(title = "无分类"))
        repo.addEntry(book, WorldbookEntryDraft(title = "校长", categoryId = people))
        repo.addEntry(book, WorldbookEntryDraft(title = "图书馆", categoryId = places))
        repo.addEntry(book, WorldbookEntryDraft(title = "钟楼", categoryId = places))

        assertEquals(listOf("图书馆", "钟楼", "校长", "无分类"), titles(repo.entriesInReadingOrder(book)))
        assertEquals(listOf("图书馆", "钟楼", "校长", "无分类"), titles(repo.entriesPage(book, 0)))
        assertEquals(listOf("校长", "无分类"), titles(repo.entriesPage(book, 2)))

        // 拖动分类：人物排到地点前面
        repo.moveCategory(people, 0)
        assertEquals(listOf("校长", "图书馆", "钟楼", "无分类"), titles(repo.entriesInReadingOrder(book)))
        assertEquals(4, repo.entryCount(book))
        assertEquals(2, repo.categoryEntryCount(book, places))
        assertEquals(1, repo.categoryEntryCount(book, null))
    }

    @Test
    fun draggingEntriesOnlyChangesOrderAndCanCrossCategories() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        val people = repo.addCategory(book, "人物")!!
        val a = repo.addEntry(book, WorldbookEntryDraft(title = "甲", categoryId = places))!!
        val b = repo.addEntry(book, WorldbookEntryDraft(title = "乙", categoryId = places))!!
        val c = repo.addEntry(book, WorldbookEntryDraft(title = "丙", categoryId = places))!!

        repo.moveEntry(c, places, 0)
        assertEquals(listOf("丙", "甲", "乙"), titles(repo.entriesOfCategoryPage(book, places, 0)))
        // 只改了被拖的那一条
        assertEquals(repo.entry(a)!!.sortOrder, 1000L)
        assertEquals(repo.entry(b)!!.sortOrder, 2000L)

        // 拖到别的分类，也可以拖成没分类
        repo.moveEntry(a, people, 0)
        assertEquals(listOf("甲"), titles(repo.entriesOfCategoryPage(book, people, 0)))
        repo.moveEntry(b, null, 5)
        assertEquals(listOf("乙"), titles(repo.entriesOfCategoryPage(book, null, 0)))
        assertEquals(listOf("丙"), titles(repo.entriesOfCategoryPage(book, places, 0)))
    }

    @Test
    fun reorderingWorksAfterTheGapRunsOut() = runBlocking {
        val book = repo.createBook("设定")!!
        val first = repo.addEntry(book, WorldbookEntryDraft(title = "一"))!!
        val last = repo.addEntry(book, WorldbookEntryDraft(title = "二"))!!
        // 反复把新条目塞到最前面和第二个位置之间，间隔用完后要自动重新编号，顺序仍然对
        var movedId = first
        repeat(14) {
            val extra = repo.addEntry(book, WorldbookEntryDraft(title = "塞${it}"))!!
            repo.moveEntry(extra, null, 1)
            movedId = extra
        }
        val order = titles(repo.entriesOfCategoryPage(book, null, 0, 100))
        assertEquals(16, order.size)
        assertEquals("一", order.first())
        assertEquals("塞13", order[1])
        assertNotNull(repo.entry(last))
        assertNotNull(repo.entry(movedId))
    }

    @Test
    fun scopedEntriesWithoutAnyoneBoundAreDisabled() = runBlocking {
        val book = repo.createBook("设定")!!
        val id = repo.addEntry(book, WorldbookEntryDraft(title = "私人设定", scope = WorldbookScope.CHARACTER))!!
        assertFalse(repo.entry(id)!!.enabled)
        assertFalse(repo.setEntryEnabled(id, true))

        assertTrue(repo.updateEntry(id, WorldbookEntryDraft(title = "私人设定", scope = WorldbookScope.CHARACTER, bindIds = listOf(3, 3, 4))))
        assertEquals(listOf(3L, 4L), WorldbookIdList.parse(repo.entry(id)!!.bindIds))
        assertTrue(repo.entry(id)!!.enabled)

        // 改回全局后绑定清空
        assertTrue(repo.updateEntry(id, WorldbookEntryDraft(title = "私人设定")))
        assertEquals("[]", repo.entry(id)!!.bindIds)
        assertEquals(WorldbookScope.GLOBAL, repo.entry(id)!!.scope)
    }

    @Test
    fun keywordsAreCleanedAndEditingKeepsPositionUnlessCategoryChanges() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        val a = repo.addEntry(book, WorldbookEntryDraft(title = "甲", categoryId = places))!!
        val b = repo.addEntry(book, WorldbookEntryDraft(title = "乙", categoryId = places))!!

        assertTrue(
            repo.updateEntry(
                a,
                WorldbookEntryDraft(
                    title = "甲改",
                    categoryId = places,
                    triggerMode = com.island.phone.data.db.worldbook.WorldbookTrigger.KEYWORD,
                    keywords = listOf(" 钟楼 ", "", "钟楼", "图书馆"),
                ),
            ),
        )
        assertEquals(listOf("甲改", "乙"), titles(repo.entriesOfCategoryPage(book, places, 0)))
        val keywords = com.island.phone.data.db.worldbook.WorldbookKeywords.parse(repo.entry(a)!!.keywords)
        assertEquals(listOf("钟楼", "图书馆"), keywords)

        // 分类换成没分类，条目放到新位置的最后
        assertTrue(repo.updateEntry(a, WorldbookEntryDraft(title = "甲改", categoryId = null)))
        assertEquals(listOf("乙"), titles(repo.entriesOfCategoryPage(book, places, 0)))
        assertEquals(listOf("甲改"), titles(repo.entriesOfCategoryPage(book, null, 0)))
        assertNotNull(repo.entry(b))

        // 别的书的分类不能用，当作没分类
        val other = repo.createBook("别的书")!!
        val foreign = repo.addCategory(other, "外来")!!
        assertTrue(repo.updateEntry(b, WorldbookEntryDraft(title = "乙", categoryId = foreign)))
        assertNull(repo.entry(b)!!.categoryId)
    }

    @Test
    fun searchFindsTitleAndBody() = runBlocking {
        val book = repo.createBook("设定")!!
        repo.addEntry(book, WorldbookEntryDraft(title = "钟楼", body = "午夜会响"))
        repo.addEntry(book, WorldbookEntryDraft(title = "图书馆", body = "藏书很多"))
        assertEquals(listOf("钟楼"), titles(repo.searchEntries(book, "午夜")))
        assertEquals(listOf("图书馆"), titles(repo.searchEntries(book, "图书")))
        assertTrue(repo.searchEntries(book, "  ").isEmpty())
    }

    @Test
    fun deletingACategoryMovesOrDeletesItsEntries() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        val people = repo.addCategory(book, "人物")!!
        repo.addEntry(book, WorldbookEntryDraft(title = "校长", categoryId = people))
        repo.addEntry(book, WorldbookEntryDraft(title = "图书馆", categoryId = places))
        repo.addEntry(book, WorldbookEntryDraft(title = "钟楼", categoryId = places))

        // 移到另一个分类：排在那里已有条目的后面
        repo.deleteCategory(places, people, deleteEntries = false)
        assertEquals(listOf("校长", "图书馆", "钟楼"), titles(repo.entriesOfCategoryPage(book, people, 0)))
        assertEquals(1, repo.categories(book).size)

        // 一起删
        repo.deleteCategory(people, null, deleteEntries = true)
        assertEquals(0, repo.entryCount(book))
        assertTrue(repo.categories(book).isEmpty())
    }

    @Test
    fun deletingACategoryCanMoveEntriesToNoCategory() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        repo.addEntry(book, WorldbookEntryDraft(title = "散的"))
        repo.addEntry(book, WorldbookEntryDraft(title = "图书馆", categoryId = places))
        repo.deleteCategory(places, null, deleteEntries = false)
        assertEquals(listOf("散的", "图书馆"), titles(repo.entriesOfCategoryPage(book, null, 0)))
    }

    @Test
    fun deletingABookRemovesItsContentAndAllItsMountsOnly() = runBlocking {
        val a = repo.createBook("甲书")!!
        val b = repo.createBook("乙书")!!
        val cat = repo.addCategory(a, "地点")!!
        repo.addEntry(a, WorldbookEntryDraft(title = "钟楼", categoryId = cat))
        repo.addEntry(b, WorldbookEntryDraft(title = "飞船"))
        val role = savedId(characters.create(CharacterDraft(name = "阿远")))
        fun mount(book: Long, ownerType: Int, ownerId: Long, scene: String = PresetScene.CHAT) = WorldbookMountEntity(
            scene = scene,
            ownerType = ownerType,
            ownerId = ownerId,
            slot = PresetWorldbookSlot.HIGHEST,
            worldbookId = book,
        )
        db.presetDao().insertMount(mount(a, MountOwner.SCENE, 0))
        db.presetDao().insertMount(mount(a, MountOwner.CHARACTER, role, PresetScene.MEET))
        db.presetDao().insertMount(mount(b, MountOwner.SCENE, 0))

        repo.deleteBook(a)

        assertNull(repo.book(a))
        assertEquals(0, repo.entryCount(a))
        assertTrue(repo.categories(a).isEmpty())
        assertTrue(db.presetDao().mountsOfWorldbook(a).isEmpty())
        // 乙书和它的挂载原样还在
        assertEquals(1, repo.entryCount(b))
        assertEquals(1, db.presetDao().mountsOfWorldbook(b).size)
    }

    @Test
    fun copyingABookCopiesCategoriesAndEntriesButNotMounts() = runBlocking {
        val book = repo.createBook("设定")!!
        val places = repo.addCategory(book, "地点")!!
        repo.addEntry(book, WorldbookEntryDraft(title = "钟楼", body = "午夜会响", categoryId = places))
        repo.addEntry(book, WorldbookEntryDraft(title = "散的"))
        db.presetDao().insertMount(
            WorldbookMountEntity(
                scene = PresetScene.CHAT,
                slot = PresetWorldbookSlot.HIGHEST,
                worldbookId = book,
            ),
        )

        val copy = repo.copyBook(book)!!
        val again = repo.copyBook(book)!!
        assertEquals("设定 副本", repo.book(copy)!!.name)
        assertEquals("设定 副本2", repo.book(again)!!.name)

        val copiedCategories = repo.categories(copy)
        assertEquals(listOf("地点"), copiedCategories.map { it.name })
        assertTrue(copiedCategories.first().id != places)
        assertEquals(listOf("钟楼", "散的"), titles(repo.entriesInReadingOrder(copy)))
        assertEquals(copiedCategories.first().id, repo.entriesInReadingOrder(copy).first().categoryId)
        assertEquals("午夜会响", repo.entriesInReadingOrder(copy).first().body)
        assertTrue(db.presetDao().mountsOfWorldbook(copy).isEmpty())
        // 原来的书没变
        assertEquals(2, repo.entryCount(book))
        assertEquals(1, db.presetDao().mountsOfWorldbook(book).size)
    }

    @Test
    fun deletingACharacterRemovesThemFromEntriesAndDisablesTheOnesLeftEmpty() = runBlocking {
        val a = savedId(characters.create(CharacterDraft(name = "阿远")))
        val b = savedId(characters.create(CharacterDraft(name = "阿周")))
        val book = repo.createBook("设定")!!
        val onlyA = repo.addEntry(book, WorldbookEntryDraft(title = "只给阿远", scope = WorldbookScope.CHARACTER, bindIds = listOf(a)))!!
        val both = repo.addEntry(book, WorldbookEntryDraft(title = "两个人", scope = WorldbookScope.CHARACTER, bindIds = listOf(a, b)))!!
        val everyone = repo.addEntry(book, WorldbookEntryDraft(title = "大家"))!!
        // 编号和 a 长得像的另一个编号（比如 a 是 1，这里是 12），不能被误伤
        val lookalike = repo.addEntry(
            book,
            WorldbookEntryDraft(title = "长得像", scope = WorldbookScope.CHARACTER, bindIds = listOf(a * 10 + 2)),
        )!!

        assertTrue(characters.delete(a))

        val one = repo.entry(onlyA)!!
        assertFalse(one.enabled)
        assertEquals(WorldbookScope.CHARACTER, one.scope)
        assertEquals("[]", one.bindIds)
        val two = repo.entry(both)!!
        assertTrue(two.enabled)
        assertEquals(listOf(b), WorldbookIdList.parse(two.bindIds))
        assertTrue(repo.entry(everyone)!!.enabled)
        assertEquals(WorldbookScope.GLOBAL, repo.entry(everyone)!!.scope)
        assertEquals(listOf(a * 10 + 2), WorldbookIdList.parse(repo.entry(lookalike)!!.bindIds))
        assertTrue(repo.entry(lookalike)!!.enabled)
    }

    @Test
    fun deletingACharacterAlsoClearsItsMountsAndTheDeleteListMentionsEntries() = runBlocking {
        val a = savedId(characters.create(CharacterDraft(name = "阿远")))
        val book = repo.createBook("设定")!!
        db.presetDao().insertMount(
            WorldbookMountEntity(
                scene = PresetScene.CHAT,
                ownerType = MountOwner.CHARACTER,
                ownerId = a,
                slot = PresetWorldbookSlot.HIGHEST,
                worldbookId = book,
            ),
        )
        assertTrue(characters.deletePreview().any { it.contains("条目") })
        assertTrue(characters.delete(a))
        assertEquals(0, db.presetDao().mountsOfOwner(PresetScene.CHAT, MountOwner.CHARACTER, a).size)
        // 世界书本身不受影响
        assertNotNull(repo.book(book))
    }

    @Test
    fun deletingAPersonaClearsItsMountsOnly() = runBlocking {
        val keep = savedId(personas.create(PersonaDraft(name = "小林")))
        val gone = savedId(personas.create(PersonaDraft(name = "小夏")))
        val book = repo.createBook("设定")!!
        fun mount(owner: Long) = WorldbookMountEntity(
            scene = PresetScene.CHAT,
            ownerType = MountOwner.USER_PERSONA,
            ownerId = owner,
            slot = PresetWorldbookSlot.HIGHEST,
            worldbookId = book,
        )
        db.presetDao().insertMount(mount(keep))
        db.presetDao().insertMount(mount(gone))

        personas.delete(gone)

        assertEquals(1, db.presetDao().mountsOfOwner(PresetScene.CHAT, MountOwner.USER_PERSONA, keep).size)
        assertEquals(0, db.presetDao().mountsOfOwner(PresetScene.CHAT, MountOwner.USER_PERSONA, gone).size)
    }

    @Test
    fun deletingAGroupRemovesItFromEntries() = runBlocking {
        val book = repo.createBook("设定")!!
        val id = repo.addEntry(book, WorldbookEntryDraft(title = "群设定", scope = WorldbookScope.GROUP, bindIds = listOf(7)))!!
        assertEquals(1, repo.onGroupDeleted(7))
        assertFalse(repo.entry(id)!!.enabled)
        assertEquals(0, repo.onGroupDeleted(7))
    }

    @Test
    fun renamingAndSwitchingABookWorks() = runBlocking {
        val book = repo.createBook("旧名")!!
        assertTrue(repo.renameBook(book, "新名"))
        assertEquals("新名", repo.book(book)!!.name)
        assertTrue(repo.setBookEnabled(book, false))
        assertFalse(repo.book(book)!!.enabled)
        assertFalse(repo.setBookEnabled(9999, true))
        assertEquals(1, repo.bookCount())
        assertEquals(listOf(book), repo.books().map { it.id })
    }
}
