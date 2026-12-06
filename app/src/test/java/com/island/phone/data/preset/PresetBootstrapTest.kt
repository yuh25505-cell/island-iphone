package com.island.phone.data.preset

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 启动检查：空库写入官方预设、旧条目名换成定稿编号、重复跑不再改动
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresetBootstrapTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: IslandDatabase? = null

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

    private val scenes = listOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM, PresetScene.MEMORY_SUMMARY)

    @Test
    fun emptyDatabaseGetsFourOfficialPresetsWithFinalCodes() {
        runBlocking {
            val d = open()
            val boot = PresetBootstrap(d, clock = { 5000L })
            assertEquals(4, boot.run())
            assertEquals(4, d.presetDao().allProfiles().size)
            scenes.forEach { scene ->
                val list = d.presetDao().profilesOfScene(scene)
                assertEquals(1, list.size)
                assertTrue(list.single().official)
                assertTrue(list.single().inUse)
                assertEquals(5000L, list.single().createdAt)
            }
            val chat = d.presetDao().inUseOfScene(PresetScene.CHAT)!!
            val codes = d.presetDao().itemsOf(chat.id).map { it.stableCode }
            assertTrue("A6" in codes)
            assertFalse("STYLE" in codes)
            assertEquals(0, boot.run())
        }
    }

    @Test
    fun oldItemNamesBecomeFinalCodesWithoutTouchingBodies() {
        runBlocking {
            val d = open()
            d.presetMigrationDao().writeAll(
                OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
                1L,
            )
            val chat = d.presetDao().inUseOfScene(PresetScene.CHAT)!!
            val before = d.presetDao().itemsOf(chat.id)
            assertTrue(before.any { it.stableCode == "STYLE" })

            val boot = PresetBootstrap(d)
            assertTrue(boot.run() > 0)

            val after = d.presetDao().itemsOf(chat.id)
            assertTrue(after.any { it.stableCode == "A6" })
            assertFalse(after.any { it.stableCode == "STYLE" })
            assertEquals(before.map { it.id }, after.map { it.id })
            assertEquals(before.map { it.body }, after.map { it.body })
            assertEquals(before.map { it.enabled }, after.map { it.enabled })
            assertEquals(before.map { it.sortOrder }, after.map { it.sortOrder })
            assertEquals(0, boot.run())
        }
    }
}
