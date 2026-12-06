package com.island.phone.data.preset

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 启动检查：空库写入四套官方预设（用定稿编号），重复跑不再改动，已有预设的库什么都不动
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
            assertEquals(0, boot.run())
        }
    }

    @Test
    fun databaseWithPresetsIsLeftAlone() {
        runBlocking {
            val d = open()
            val id = PresetRepository(d).create(PresetScene.CHAT, "我自己的")
            assertTrue(id != null)
            val boot = PresetBootstrap(d)
            assertEquals(0, boot.run())
            val all = d.presetDao().allProfiles()
            assertEquals(1, all.size)
            assertEquals("我自己的", all.single().name)
        }
    }
}
