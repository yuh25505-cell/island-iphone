package com.island.phone.data.character

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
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
class CharacterRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: IslandDatabase
    private lateinit var registry: CharacterDeleteRegistry
    private lateinit var characters: CharacterRepository
    private lateinit var personas: PersonaRepository
    private val deletedAvatars = mutableListOf<String>()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, IslandDatabase::class.java).allowMainThreadQueries().build()
        registry = CharacterDeleteRegistry().also { CharacterCleanups.registerBuiltIn(it, db) }
        characters = CharacterRepository(db, registry, { deletedAvatars.add(it) })
        personas = PersonaRepository(db, { deletedAvatars.add(it) })
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun savedId(result: SaveResult): Long = (result as SaveResult.Saved).id

    private fun record(ownerId: Long, hash: String) = MemoryRecordEntity(
        ownerScope = MemoryOwnerScope.CHARACTER,
        ownerId = ownerId,
        visibility = MemoryVisibility.PRIVATE,
        sourceApp = "chat",
        sourceType = "chat",
        eventTimeStart = 1000L,
        recordedAt = 2000L,
        updatedAt = 2000L,
        timePrecision = TimePrecision.DAY,
        timezone = "Asia/Shanghai",
        content = "一起看日出$hash",
        summary = "一起看日出$hash",
        importance = 3,
        confidence = 0.9,
        memoryType = MemoryType.EVENT,
        contentHash = hash,
    )

    // 从只有聊天消息表的第 1 版一路升到最新版，Room 打开时会把迁移后的表和实体对一遍，对不上就报错
    @Test
    fun upgradeFromVersionOneMatchesEntities() {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        raw.execSQL(
            "CREATE TABLE IF NOT EXISTS `messages` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`charId` INTEGER NOT NULL, " +
                "`sessionId` INTEGER NOT NULL, " +
                "`senderType` INTEGER NOT NULL, " +
                "`kind` INTEGER NOT NULL, " +
                "`content` TEXT NOT NULL, " +
                "`filePath` TEXT, " +
                "`createdAt` INTEGER NOT NULL)",
        )
        raw.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_charId_createdAt_id` ON `messages` (`charId`, `createdAt`, `id`)")
        raw.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_sessionId_createdAt_id` ON `messages` (`sessionId`, `createdAt`, `id`)")
        raw.version = 1
        raw.close()

        val migrated = IslandDatabase.build(context)
        try {
            migrated.openHelper.writableDatabase
            val repo = CharacterRepository(migrated, CharacterDeleteRegistry())
            val id = savedId(runBlocking { repo.create(CharacterDraft(name = "阿远")) })
            assertNotNull(runBlocking { repo.get(id) })
        } finally {
            migrated.close()
        }
    }

    @Test
    fun namesMustBeUniqueAcrossCharactersNpcsAndPersonas() = runBlocking {
        savedId(characters.create(CharacterDraft(name = "阿远")))
        assertEquals(SaveResult.NameTaken, characters.create(CharacterDraft(name = "阿远", isNpc = true)))
        assertEquals(SaveResult.NameTaken, characters.create(CharacterDraft(name = "  阿远  ")))
        assertEquals(SaveResult.NameTaken, personas.create(PersonaDraft(name = "阿远")))
        assertEquals(SaveResult.NameEmpty, characters.create(CharacterDraft(name = "   ")))

        savedId(personas.create(PersonaDraft(name = "小林")))
        assertEquals(SaveResult.NameTaken, characters.create(CharacterDraft(name = "小林")))
        assertTrue(characters.nameTaken("小林"))
        assertFalse(characters.nameTaken("没人叫这个"))
    }

    @Test
    fun editingKeepsOwnNameAndBumpsCardVersion() = runBlocking {
        val id = savedId(characters.create(CharacterDraft(name = "阿远", persona = "旧")))
        val other = savedId(characters.create(CharacterDraft(name = "阿周")))
        characters.setLifeStageSummary(id, "刚毕业", editedByUser = true)

        assertEquals(SaveResult.Saved(id), characters.update(id, CharacterDraft(name = "阿远", persona = "新")))
        val after = characters.get(id)!!
        assertEquals("新", after.persona)
        assertEquals(2, after.cardVersion)
        // 编辑角色卡不会冲掉人生阶段摘要
        assertEquals("刚毕业", after.lifeStageSummary)
        assertTrue(after.lifeStageEdited)

        assertEquals(SaveResult.NameTaken, characters.update(other, CharacterDraft(name = "阿远")))
        assertEquals(SaveResult.NotFound, characters.update(9999, CharacterDraft(name = "没有的人")))
    }

    @Test
    fun listsSplitIntoCharactersAndNpcs() = runBlocking {
        savedId(characters.create(CharacterDraft(name = "阿远")))
        savedId(characters.create(CharacterDraft(name = "路人甲", isNpc = true)))
        assertEquals(listOf("阿远"), characters.page(isNpc = false, offset = 0).map { it.name })
        assertEquals(listOf("路人甲"), characters.page(isNpc = true, offset = 0).map { it.name })
        assertEquals(listOf("路人甲"), characters.search("路人").map { it.name })
        assertEquals(1, characters.count(isNpc = true))
    }

    @Test
    fun npcCanBindSeveralRolesOrNone() = runBlocking {
        val a = savedId(characters.create(CharacterDraft(name = "阿远")))
        val b = savedId(characters.create(CharacterDraft(name = "阿周")))
        // 重复的、不存在的会被丢掉，其余从小到大排好
        val npc = savedId(characters.create(CharacterDraft(name = "路人甲", isNpc = true, roleIds = listOf(b, a, a, 9999))))
        assertEquals(listOf(a, b), characters.boundRoleIds(npc))
        assertEquals(listOf("阿周", "阿远").sorted(), characters.boundRoles(npc).map { it.name }.sorted())

        // 一个都不绑也能保存
        val free = savedId(characters.create(CharacterDraft(name = "路人乙", isNpc = true)))
        assertTrue(characters.boundRoleIds(free).isEmpty())

        // 普通角色不留绑定；NPC 不能绑另一个 NPC
        val plain = savedId(characters.create(CharacterDraft(name = "阿夏", roleIds = listOf(a))))
        assertTrue(characters.boundRoleIds(plain).isEmpty())
        val tryNpc = savedId(characters.create(CharacterDraft(name = "路人丙", isNpc = true, roleIds = listOf(npc))))
        assertTrue(characters.boundRoleIds(tryNpc).isEmpty())

        // 重新编辑可以换绑；关掉 NPC 后绑定一起清掉
        assertEquals(SaveResult.Saved(npc), characters.update(npc, CharacterDraft(name = "路人甲", isNpc = true, roleIds = listOf(a))))
        assertEquals(listOf(a), characters.boundRoleIds(npc))
        assertEquals(SaveResult.Saved(npc), characters.update(npc, CharacterDraft(name = "路人甲", isNpc = false, roleIds = listOf(a))))
        assertTrue(characters.boundRoleIds(npc).isEmpty())
    }

    @Test
    fun deletingARoleOrNpcClearsBindingsButKeepsTheOthers() = runBlocking {
        val a = savedId(characters.create(CharacterDraft(name = "阿远")))
        val b = savedId(characters.create(CharacterDraft(name = "阿周")))
        val npc1 = savedId(characters.create(CharacterDraft(name = "路人甲", isNpc = true, roleIds = listOf(a, b))))
        val npc2 = savedId(characters.create(CharacterDraft(name = "路人乙", isNpc = true, roleIds = listOf(a))))

        // 删角色：绑它的 NPC 还在，只是少一个绑定
        assertTrue(characters.delete(a))
        assertNotNull(characters.get(npc1))
        assertEquals(listOf(b), characters.boundRoleIds(npc1))
        assertTrue(characters.boundRoleIds(npc2).isEmpty())

        // 删 NPC：它的绑定一起没了，角色不受影响
        assertTrue(characters.delete(npc1))
        assertNotNull(characters.get(b))
        assertEquals(0, db.characterDao().npcsOf(b).size)
    }

    @Test
    fun deletingACharacterClearsRegisteredDataOfThatCharacterOnly() = runBlocking {
        val a = savedId(characters.create(CharacterDraft(name = "阿远", avatarPath = "/files/a.png")))
        val b = savedId(characters.create(CharacterDraft(name = "阿周")))
        db.memoryDao().insertRecordWithIndex(record(a, "ha"))
        db.memoryDao().insertRecordWithIndex(record(b, "hb"))
        val mount = { owner: Long ->
            WorldbookMountEntity(
                scene = PresetScene.CHAT,
                ownerType = MountOwner.CHARACTER,
                ownerId = owner,
                slot = PresetWorldbookSlot.HIGHEST,
                worldbookId = 7,
            )
        }
        db.presetDao().insertMount(mount(a))
        db.presetDao().insertMount(mount(b))

        // 记忆、关系设定和绑定、世界书挂载，一共三项
        assertEquals(3, characters.deletePreview().size)
        assertTrue(characters.delete(a))

        assertNull(characters.get(a))
        assertEquals(0, db.memoryDao().countByOwner(MemoryOwnerScope.CHARACTER, a))
        assertEquals(1, db.memoryDao().countByOwner(MemoryOwnerScope.CHARACTER, b))
        assertEquals(0, db.presetDao().mountsOfOwner(PresetScene.CHAT, MountOwner.CHARACTER, a).size)
        assertEquals(1, db.presetDao().mountsOfOwner(PresetScene.CHAT, MountOwner.CHARACTER, b).size)
        assertEquals(listOf("/files/a.png"), deletedAvatars)
        assertFalse(characters.delete(a))
    }

    @Test
    fun aFailingCleanupRollsBackTheWholeDelete() = runBlocking {
        val id = savedId(characters.create(CharacterDraft(name = "阿远")))
        db.memoryDao().insertRecordWithIndex(record(id, "ha"))
        registry.register("boom", "会出错的清理") { throw IllegalStateException("boom") }

        val failed = runCatching { characters.delete(id) }.isFailure
        assertTrue(failed)
        assertNotNull(characters.get(id))
        assertEquals(1, db.memoryDao().countByOwner(MemoryOwnerScope.CHARACTER, id))
        assertTrue(deletedAvatars.isEmpty())
    }

    @Test
    fun firstPersonaIsCurrentAndSwitchingKeepsExactlyOne() = runBlocking {
        val a = savedId(personas.create(PersonaDraft(name = "小林")))
        val b = savedId(personas.create(PersonaDraft(name = "小夏")))
        assertEquals(a, personas.current()!!.id)

        assertTrue(personas.setCurrent(b))
        assertEquals(b, personas.current()!!.id)
        assertEquals(1, personas.all().count { it.isCurrent })
        assertFalse(personas.setCurrent(9999))
    }

    @Test
    fun deletingTheCurrentPersonaSwitchesAndTheLastOneStays() = runBlocking {
        val a = savedId(personas.create(PersonaDraft(name = "小林", avatarPath = "/files/p.png")))
        val b = savedId(personas.create(PersonaDraft(name = "小夏")))
        personas.setCurrent(a)

        assertEquals(PersonaDeleteResult.DELETED, personas.delete(a))
        assertEquals(b, personas.current()!!.id)
        assertEquals(listOf("/files/p.png"), deletedAvatars)

        assertEquals(PersonaDeleteResult.LAST_ONE, personas.delete(b))
        assertEquals(1, personas.count())
        assertEquals(PersonaDeleteResult.NOT_FOUND, personas.delete(9999))
    }
}
