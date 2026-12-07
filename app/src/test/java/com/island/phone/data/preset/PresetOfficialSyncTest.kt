package com.island.phone.data.preset

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.prompt.MEET_TIME_TEXT
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.ai.prompt.STYLE_TEXT
import com.island.phone.ai.prompt.WORLD_SETTING_GENERAL_TEXT
import com.island.phone.ai.prompt.WORLD_SETTING_TEXT
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetItemEntity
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

// 手机里已装好的预设跟上新分法：保留顺序和开关、没改过的换新文字、改过的保留、补缺的、清掉不再属于该场景的、重复跑不再变
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresetOfficialSyncTest {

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

    private suspend fun inUse(d: IslandDatabase, scene: String) = d.presetDao().inUseOfScene(scene)!!

    private suspend fun itemsOf(d: IslandDatabase, scene: String): List<PresetItemEntity> =
        d.presetDao().itemsOf(inUse(d, scene).id)

    private suspend fun item(d: IslandDatabase, scene: String, code: String): PresetItemEntity =
        itemsOf(d, scene).first { it.stableCode == code }

    private suspend fun snapshot(d: IslandDatabase) =
        d.presetDao().allProfiles().map { it to d.presetDao().itemsOf(it.id) }

    private suspend fun installedAndRerun(d: IslandDatabase): PresetBootstrap {
        val boot = PresetBootstrap(d, clock = { 1L })
        boot.run()
        return boot
    }

    @Test
    fun freshOfficialPresetsAreLeftExactlyAsTheyAreNoMatterHowManyTimesItRuns() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val before = snapshot(d)
            assertEquals(0, boot.run())
            assertEquals(0, boot.run())
            assertEquals(before, snapshot(d))
        }
    }

    @Test
    fun oldChatPresetGetsNewTextAndPhoneChannelButKeepsYourOrderSwitchesAndEdits() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val dao = d.presetDao()
            val chat = inUse(d, PresetScene.CHAT)

            // 模拟旧的聊天预设：世界设定是整份的旧文字，没有「手机与渠道」
            val a2 = item(d, PresetScene.CHAT, "A2")
            dao.updateItem(a2.copy(body = WORLD_SETTING_TEXT, defaultBody = WORLD_SETTING_TEXT))
            dao.deleteItem(item(d, PresetScene.CHAT, "A13").id)
            // 你自己调过的：改了文风的文字、关了真人感之外的一条、把世界书协同说明拖到最前面
            val a6 = item(d, PresetScene.CHAT, "A6")
            dao.updateItem(a6.copy(body = "我的文风"))
            val a5 = item(d, PresetScene.CHAT, "A5")
            dao.updateItem(a5.copy(enabled = false))
            dao.moveItem(chat.id, item(d, PresetScene.CHAT, "A8").id, 0)
            val orderBefore = itemsOf(d, PresetScene.CHAT).map { it.stableCode }

            boot.run()

            val after = itemsOf(d, PresetScene.CHAT)
            val codes = after.map { it.stableCode }
            val newA2 = after.first { it.stableCode == "A2" }
            assertEquals(WORLD_SETTING_GENERAL_TEXT, newA2.body)
            assertEquals(WORLD_SETTING_GENERAL_TEXT, newA2.defaultBody)
            assertEquals(codes.indexOf("A2") + 1, codes.indexOf("A13"))
            val newA6 = after.first { it.stableCode == "A6" }
            assertEquals("我的文风", newA6.body)
            assertEquals(STYLE_TEXT, newA6.defaultBody)
            assertFalse(after.first { it.stableCode == "A5" }.enabled)
            assertEquals(orderBefore, codes.filter { it != "A13" })
            assertEquals("A8", codes.first())
        }
    }

    @Test
    fun copyOfTheOfficialPresetIsTidiedToo() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val repo = PresetRepository(d, clock = { 5L })
            val copyId = repo.copy(inUse(d, PresetScene.CHAT).id)!!
            d.presetDao().deleteItem(d.presetDao().itemsOf(copyId).first { it.stableCode == "A13" }.id)

            boot.run()

            assertTrue(d.presetDao().itemsOf(copyId).any { it.stableCode == "A13" })
        }
    }

    @Test
    fun oldMeetPresetLosesChatOnlyItemsAndGetsTheMeetTime() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val dao = d.presetDao()
            val meet = inUse(d, PresetScene.MEET)
            val chatItems = itemsOf(d, PresetScene.CHAT)

            // 模拟旧的相遇预设：带着聊天专用的几条（其中一条还被改过），时间提醒是聊天那一份
            dao.appendItem(chatItems.first { it.stableCode == "A4" }.copy(id = 0, presetId = meet.id))
            dao.appendItem(chatItems.first { it.stableCode == "A5" }.copy(id = 0, presetId = meet.id, body = "我改过的聊天习惯"))
            dao.appendItem(chatItems.first { it.stableCode == "B3" }.copy(id = 0, presetId = meet.id))
            val time = item(d, PresetScene.MEET, "B4")
            dao.updateItem(
                time.copy(
                    displayName = "时间与上次对话",
                    body = PromptSlot.TIME.defaultText,
                    defaultBody = PromptSlot.TIME.defaultText,
                ),
            )

            boot.run()

            val after = itemsOf(d, PresetScene.MEET)
            listOf("A4", "A5", "B3").forEach { code ->
                assertFalse(code, after.any { it.stableCode == code })
            }
            val newTime = after.first { it.stableCode == "B4" }
            assertEquals("时间", newTime.displayName)
            assertEquals(MEET_TIME_TEXT, newTime.body)
            assertEquals(MEET_TIME_TEXT, newTime.defaultBody)
        }
    }

    @Test
    fun oldSummaryPresetGetsCharacterAndUserRightAfterTheHighestWorldbook() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val dao = d.presetDao()
            dao.deleteItem(item(d, PresetScene.MEMORY_SUMMARY, "A11").id)
            dao.deleteItem(item(d, PresetScene.MEMORY_SUMMARY, "A12").id)
            assertEquals(listOf("A1", "C37", "C27", "C36"), itemsOf(d, PresetScene.MEMORY_SUMMARY).map { it.stableCode })

            boot.run()

            assertEquals(
                listOf("A1", "A11", "A12", "C37", "C27", "C36"),
                itemsOf(d, PresetScene.MEMORY_SUMMARY).map { it.stableCode },
            )
        }
    }

    @Test
    fun oldDreamPresetLosesStateAndDriveAndTheLifeItemIsLimitedToDreamTask() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val dao = d.presetDao()
            val dream = inUse(d, PresetScene.DREAM)
            val chatItems = itemsOf(d, PresetScene.CHAT)
            dao.appendItem(chatItems.first { it.stableCode == "B3" }.copy(id = 0, presetId = dream.id))
            dao.appendItem(chatItems.first { it.stableCode == "B5" }.copy(id = 0, presetId = dream.id))
            dao.updateItem(item(d, PresetScene.DREAM, "A3").copy(taskLimit = "[]"))

            boot.run()

            val after = itemsOf(d, PresetScene.DREAM)
            assertFalse(after.any { it.stableCode == "B3" || it.stableCode == "B5" })
            assertEquals("[\"dream\"]", after.first { it.stableCode == "A3" }.taskLimit)
        }
    }

    @Test
    fun yourOwnItemsAndYourOwnBlankPresetsAreNeverTouched() {
        runBlocking {
            val d = open()
            val boot = installedAndRerun(d)
            val repo = PresetRepository(d, clock = { 7L })
            val chat = inUse(d, PresetScene.CHAT)
            val customId = repo.addItem(chat.id, PresetItemDraft("我的条目", "标题", "正文", listOf("chat")))!!
            val blankId = repo.create(PresetScene.MEET, "我自己的")!!
            val blankBefore = d.presetDao().itemsOf(blankId)
            val customBefore = d.presetDao().itemById(customId)!!

            boot.run()

            assertEquals(customBefore, d.presetDao().itemById(customId))
            assertEquals(customId, d.presetDao().itemsOf(chat.id).last().id)
            assertEquals(blankBefore, d.presetDao().itemsOf(blankId))
            assertTrue(blankBefore.isEmpty())
        }
    }

    @Test
    fun restoringDefaultsAlsoClearsOfficialItemsThatNoLongerBelongButKeepsYourOwn() {
        runBlocking {
            val d = open()
            installedAndRerun(d)
            val repo = PresetRepository(d, clock = { 9L })
            val meet = inUse(d, PresetScene.MEET)
            val chatItems = itemsOf(d, PresetScene.CHAT)
            d.presetDao().appendItem(chatItems.first { it.stableCode == "A4" }.copy(id = 0, presetId = meet.id))
            val customId = repo.addItem(meet.id, PresetItemDraft("我的条目", "标题", "正文", listOf("encounter")))!!

            assertTrue(repo.restoreProfileDefaults(meet.id))

            val after = d.presetDao().itemsOf(meet.id)
            assertFalse(after.any { it.stableCode == "A4" })
            assertEquals(customId, after.last().id)
            assertEquals(
                com.island.phone.ai.preset.official.MeetPresetOfficial.seed()!!.items.map { it.item.stableCode },
                after.dropLast(1).map { it.stableCode },
            )
        }
    }
}
