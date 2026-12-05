package com.island.phone.data.preset

import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 新版预设文件：写得不规矩的文件也能读进来，缺的补上、错的换成默认；整个文件不对才拒绝
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresetTransferTest {

    @Test
    fun looseFileIsRepairedInsteadOfRejected() {
        val raw = """{"format":"island-preset","version":1,"presets":[{"scene":"chat","name":"  ","items":[
            {"code":"A","name":"一","source":9,"tag":-1,"body":"x"},
            {"code":"A","name":"二","tasks":["chat",""," "],"body":"y"},
            {"name":"三"}]}]}"""
        val seed = PresetTransfer.parse(raw, 5L)!!.single()
        assertEquals("导入的预设", seed.profile.name)
        assertEquals("chat", seed.profile.scene)
        assertFalse(seed.profile.official)
        assertFalse(seed.profile.inUse)
        val items = seed.items.map { it.item }
        assertEquals(listOf("A", "A_1", "custom_import_2"), items.map { it.stableCode })
        assertEquals(listOf("一", "二", "三"), items.map { it.displayName })
        assertEquals(PresetItemSource.FIXED_TEXT, items[0].contentSource)
        assertEquals(PresetItemTag.CUSTOM, items[0].itemTag)
        assertEquals("[\"chat\"]", items[1].taskLimit)
        assertEquals("[]", items[2].taskLimit)
        assertEquals(listOf(1000L, 2000L, 3000L), items.map { it.sortOrder })
        assertEquals(listOf(false, false, true), items.map { it.deletable })
    }

    @Test
    fun wrongFilesAreRejected() {
        assertNull(PresetTransfer.parse("", 1L))
        assertNull(PresetTransfer.parse("[1,2]", 1L))
        assertNull(PresetTransfer.parse("{\"format\":\"island-preset\"}", 1L))
        assertNull(PresetTransfer.parse("{\"format\":\"island-preset\",\"presets\":[]}", 1L))
        assertNull(PresetTransfer.parse("{\"format\":\"island-preset\",\"presets\":[{\"scene\":\"\"}]}", 1L))
        assertNull(PresetTransfer.parse("{\"format\":\"island-prompt\",\"presets\":[]}", 1L))
    }
}
