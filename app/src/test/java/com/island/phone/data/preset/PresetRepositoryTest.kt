package com.island.phone.data.preset

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.settings.PromptTransfer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 预设读写层：复制只复制条目、官方不能删、拖动和编辑和撤销和恢复默认、导入导出（新旧两种文件）
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresetRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: IslandDatabase? = null
    private var tick = 1000L

    @After
    fun cleanup() {
        db?.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun open(): IslandDatabase {
        val opened = IslandDatabase.build(context)
        db = opened
        opened.openHelper.writableDatabase
        return opened
    }

    private fun repo(d: IslandDatabase) = PresetRepository(d, clock = { tick++ })

    // 放进四套官方预设（和旧预设迁移之后的样子一样）
    private suspend fun seedOfficial(d: IslandDatabase) {
        d.presetMigrationDao().writeAll(
            OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
            1L,
        )
    }

    private suspend fun officialChat(d: IslandDatabase) = d.presetDao().inUseOfScene(PresetScene.CHAT)!!

    private suspend fun itemOf(d: IslandDatabase, presetId: Long, code: String): PresetItemEntity =
        d.presetDao().itemsOf(presetId).first { it.stableCode == code }

    private fun mount(worldbookId: Long) = WorldbookMountEntity(
        scene = PresetScene.CHAT,
        slot = PresetWorldbookSlot.AFTER,
        worldbookId = worldbookId,
    )

    @Test
    fun copyKeepsItemsButNotMountsAndIsNotOfficial() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            d.presetDao().insertMount(mount(7))

            val newId = r.copy(chat.id)!!
            val copy = d.presetDao().profileById(newId)!!
            assertEquals("聊天预设 副本", copy.name)
            assertFalse(copy.official)
            assertFalse(copy.inUse)
            assertEquals(d.presetDao().countItems(chat.id), d.presetDao().countItems(newId))
            assertEquals(1, d.presetDao().mountsOfWorldbook(7).size)
            assertEquals("聊天预设 副本 2", d.presetDao().profileById(r.copy(chat.id)!!)!!.name)
        }
    }

    @Test
    fun renameRefusesBlankName() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            assertEquals(PresetRenameResult.NAME_EMPTY, r.rename(chat.id, "   "))
            assertEquals(PresetRenameResult.RENAMED, r.rename(chat.id, "新名字"))
            assertEquals("新名字", d.presetDao().profileById(chat.id)!!.name)
            assertEquals(PresetRenameResult.NOT_FOUND, r.rename(99999, "x"))
        }
    }

    @Test
    fun officialCannotBeDeletedAndUserPresetHandsBackInUse() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val official = officialChat(d)
            assertEquals(PresetDeleteResult.OFFICIAL, r.delete(official.id))

            val copyId = r.copy(official.id)!!
            r.setInUse(copyId)
            assertEquals(copyId, d.presetDao().inUseOfScene(PresetScene.CHAT)!!.id)
            d.presetDao().insertMount(mount(7))

            assertEquals(PresetDeleteResult.DELETED, r.delete(copyId))
            assertNull(d.presetDao().profileById(copyId))
            assertEquals(0, d.presetDao().countItems(copyId))
            assertEquals(official.id, d.presetDao().inUseOfScene(PresetScene.CHAT)!!.id)
            assertEquals(1, d.presetDao().mountsOfWorldbook(7).size)
            assertEquals(PresetDeleteResult.NOT_FOUND, r.delete(copyId))
        }
    }

    @Test
    fun draggingManyTimesKeepsEveryItemOnceInStrictOrder() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            val ids = d.presetDao().itemsOf(chat.id).map { it.id }
            repeat(60) { i ->
                r.move(chat.id, ids[i % ids.size], (i * 7) % ids.size)
            }
            val after = d.presetDao().itemsOf(chat.id)
            assertEquals(ids.size, after.size)
            assertEquals(ids.toSet(), after.map { it.id }.toSet())
            assertEquals(after.size, after.map { it.sortOrder }.toSet().size)

            val last = after.last().id
            r.move(chat.id, last, 0)
            assertEquals(last, d.presetDao().itemsOf(chat.id).first().id)
        }
    }

    @Test
    fun editKeepsFiveHistoriesAndUndoStepsBack() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            val style = itemOf(d, chat.id, "STYLE")
            for (n in 1..7) {
                assertEquals(
                    PresetItemResult.OK,
                    r.updateItem(style.id, PresetItemEdit(style.displayName, style.promptTitle, "版本$n")),
                )
            }
            assertEquals(5, r.history.list(style.id).size)
            assertEquals("版本7", d.presetDao().itemById(style.id)!!.body)

            assertTrue(r.history.undo(style.id))
            assertEquals("版本6", d.presetDao().itemById(style.id)!!.body)
            assertEquals(4, r.history.list(style.id).size)
            assertTrue(r.history.undo(style.id))
            assertEquals("版本5", d.presetDao().itemById(style.id)!!.body)

            val older = r.history.list(style.id).last()
            assertTrue(r.history.restore(style.id, older.id))
            assertEquals(older.body, d.presetDao().itemById(style.id)!!.body)

            assertEquals(PresetItemResult.NAME_EMPTY, r.updateItem(style.id, PresetItemEdit(" ", "", "x")))
        }
    }

    @Test
    fun restoreItemDefaultBringsBackDefaultBodyAndCanBeUndone() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            val style = itemOf(d, chat.id, "STYLE")
            r.updateItem(style.id, PresetItemEdit(style.displayName, style.promptTitle, "改过了"))
            assertTrue(r.restoreItemDefault(style.id))
            assertEquals(style.defaultBody, d.presetDao().itemById(style.id)!!.body)
            assertTrue(r.history.undo(style.id))
            assertEquals("改过了", d.presetDao().itemById(style.id)!!.body)
        }
    }

    @Test
    fun restoreProfileDefaultsOnlyTouchesThatPresetAndKeepsCustomItems() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val official = officialChat(d)
            val copyId = r.copy(official.id)!!
            val officialCodes = builtinOfficialSeed(PresetScene.CHAT)!!.items.map { it.item.stableCode }

            val officialStyle = itemOf(d, official.id, "STYLE")
            val copyStyle = itemOf(d, copyId, "STYLE")
            r.updateItem(officialStyle.id, PresetItemEdit(officialStyle.displayName, officialStyle.promptTitle, "官方这套改的"))
            r.updateItem(copyStyle.id, PresetItemEdit(copyStyle.displayName, copyStyle.promptTitle, "副本这套改的"))
            r.setEnabled(copyStyle.id, false)
            r.move(copyId, copyStyle.id, 0)

            assertTrue(r.restoreProfileDefaults(copyId))
            val restored = d.presetDao().itemsOf(copyId)
            assertEquals(officialCodes, restored.map { it.stableCode })
            assertEquals(copyStyle.defaultBody, itemOf(d, copyId, "STYLE").body)
            assertEquals(copyStyle.enabled, itemOf(d, copyId, "STYLE").enabled)
            assertEquals("官方这套改的", d.presetDao().itemById(officialStyle.id)!!.body)

            val customId = r.addItem(copyId, PresetItemDraft("我的条目", "标题", "正文"))!!
            r.move(copyId, customId, 0)
            assertTrue(r.restoreProfileDefaults(copyId))
            val again = d.presetDao().itemsOf(copyId)
            assertEquals(customId, again.last().id)
            assertEquals(officialCodes, again.dropLast(1).map { it.stableCode })
        }
    }

    @Test
    fun onlyCustomItemsCanBeDeleted() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            val before = d.presetDao().countItems(chat.id)
            val customId = r.addItem(chat.id, PresetItemDraft("我的条目", "标题", "正文", listOf("chat")))!!
            assertEquals(before + 1, d.presetDao().countItems(chat.id))
            assertEquals(customId, d.presetDao().itemsOf(chat.id).last().id)
            assertNull(r.addItem(chat.id, PresetItemDraft("  ")))

            assertFalse(r.deleteItem(itemOf(d, chat.id, "STYLE").id))
            assertTrue(r.deleteItem(customId))
            assertEquals(before, d.presetDao().countItems(chat.id))
        }
    }

    @Test
    fun exportThenImportGivesTheSameItemsAsANonOfficialCopy() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val chat = officialChat(d)
            val style = itemOf(d, chat.id, "STYLE")
            r.updateItem(style.id, PresetItemEdit(style.displayName, style.promptTitle, "导出的正文\n带\"引号\""))
            r.setEnabled(style.id, false)
            r.addItem(chat.id, PresetItemDraft("我的条目", "标题", "正文", listOf("chat")))
            val before = d.presetDao().itemsOf(chat.id)

            val raw = r.export(chat.id)!!
            assertEquals(1, r.importFrom(raw))

            val imported = d.presetDao().profilesOfScene(PresetScene.CHAT).last()
            assertEquals("聊天预设 2", imported.name)
            assertFalse(imported.official)
            assertFalse(imported.inUse)
            val after = d.presetDao().itemsOf(imported.id)
            assertEquals(before.map { it.stableCode }, after.map { it.stableCode })
            assertEquals(before.map { it.displayName }, after.map { it.displayName })
            assertEquals(before.map { it.promptTitle }, after.map { it.promptTitle })
            assertEquals(before.map { it.body }, after.map { it.body })
            assertEquals(before.map { it.defaultBody }, after.map { it.defaultBody })
            assertEquals(before.map { it.enabled }, after.map { it.enabled })
            assertEquals(before.map { it.taskLimit }, after.map { it.taskLimit })
            assertEquals(before.map { it.deletable }, after.map { it.deletable })
            assertEquals(before.map { it.contentSource }, after.map { it.contentSource })
            assertEquals(before.map { it.itemTag }, after.map { it.itemTag })
        }
    }

    @Test
    fun oldFormatFileIsSplitIntoScenesAndNeverOfficial() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val raw = PromptTransfer.export(PromptDefaults.preset())

            assertEquals(4, r.importFrom(raw))
            assertEquals(8, d.presetDao().allProfiles().size)
            assertEquals(4, d.presetDao().allProfiles().count { it.official })
            assertEquals(
                listOf("聊天预设", "聊天预设 2"),
                d.presetDao().profilesOfScene(PresetScene.CHAT).map { it.name },
            )
            listOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM, PresetScene.MEMORY_SUMMARY).forEach { scene ->
                assertEquals(1, d.presetDao().profilesOfScene(scene).count { it.inUse })
            }
        }
    }

    @Test
    fun importIntoEmptyDatabaseMakesFirstPresetOfEachSceneInUse() {
        runBlocking {
            val d = open()
            val r = repo(d)
            assertEquals(4, r.importFrom(PromptTransfer.export(PromptDefaults.preset())))
            listOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM, PresetScene.MEMORY_SUMMARY).forEach { scene ->
                val list = d.presetDao().profilesOfScene(scene)
                assertEquals(1, list.size)
                assertTrue(list.single().inUse)
                assertFalse(list.single().official)
            }
        }
    }

    @Test
    fun badFileWritesNothing() {
        runBlocking {
            val d = open()
            val r = repo(d)
            assertNull(r.importFrom("这不是预设"))
            assertNull(r.importFrom("{\"format\":\"island-preset\",\"presets\":[{\"name\":\"x\"}]}"))
            assertNull(r.importFrom("{\"format\":\"别的格式\",\"presets\":[]}"))
            assertEquals(0, d.presetMigrationDao().profileCount())
        }
    }

    @Test
    fun presetForFollowsInUseAndFallsBackToOfficial() {
        runBlocking {
            val d = open()
            seedOfficial(d)
            val r = repo(d)
            val official = officialChat(d)
            val copyId = r.copy(official.id)!!
            r.setInUse(copyId)
            val bundle = r.presetFor(PresetScene.CHAT)!!
            assertEquals(copyId, bundle.profile.id)
            assertEquals(bundle.items.map { it.sortOrder }.sorted(), bundle.items.map { it.sortOrder })
            assertNull(r.presetFor("没有这个场景"))

            d.openHelper.writableDatabase.execSQL("UPDATE preset_profiles SET inUse = 0")
            assertEquals(official.id, r.presetFor(PresetScene.CHAT)!!.profile.id)
        }
    }
}
