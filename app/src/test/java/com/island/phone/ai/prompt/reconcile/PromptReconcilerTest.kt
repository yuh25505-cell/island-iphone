package com.island.phone.ai.prompt.reconcile

import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.ai.prompt.PromptGroup
import com.island.phone.ai.prompt.PromptModule
import com.island.phone.data.db.preset.PresetScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptReconcilerTest {

    @Test
    fun defaultPresetMatchesInEveryNarrativeScene() {
        val cases = PromptReconciler.runPreset(PromptDefaults.preset())
        assertTrue(cases.isNotEmpty())
        val bad = cases.filter { it.scene != PresetScene.MEMORY_SUMMARY && it.status != CaseStatus.SAME }
        assertEquals(emptyList<String>(), bad.map { it.label })
    }

    @Test
    fun memorySummaryDifferencesAreAllByDesign() {
        val cases = PromptReconciler.runPreset(PromptDefaults.preset()).filter { it.scene == PresetScene.MEMORY_SUMMARY }
        assertTrue(cases.isNotEmpty())
        assertTrue(cases.all { it.status != CaseStatus.DIFFERENT })
        assertTrue(cases.any { it.status == CaseStatus.EXPECTED })
    }

    @Test
    fun defaultPresetPassesTheWholeReport() {
        val report = PromptReconciler.run(listOf(PromptDefaults.preset()))
        assertTrue(report.allClear)
        assertTrue(report.message().contains("有差异 0 组"))
        assertTrue(report.message().contains("全部通过"))
    }

    @Test
    fun customAndDisabledItemsStillMatch() {
        val base = PromptDefaults.preset()
        val custom = PromptModule(
            id = "my1",
            slot = null,
            group = PromptGroup.B,
            title = "我的条目",
            enabled = true,
            text = "{{char}}和{{user}}",
            modelTitle = "我的标题",
        )
        val modules = PromptDefaults.normalize(base.modules + custom)
        val off = modules.map { if (it.slot?.key == "A3") it.copy(enabled = false) else it }
        val cases = PromptReconciler.runPreset(base.copy(modules = off)).filter { it.scene != PresetScene.MEMORY_SUMMARY }
        assertTrue(cases.isNotEmpty())
        assertEquals(emptyList<String>(), cases.filter { it.status != CaseStatus.SAME }.map { it.label })
    }

    @Test
    fun shuffledPresetIsCaughtAsOrderDifference() {
        val preset = PromptDefaults.preset()
        val shuffled = preset.copy(modules = preset.modules.reversed())
        val cases = PromptReconciler.runPreset(shuffled).filter { it.scene == PresetScene.CHAT }
        assertTrue(cases.isNotEmpty())
        assertTrue(cases.all { it.status == CaseStatus.DIFFERENT })
        assertTrue(cases.all { c -> c.diffs.any { it.kind == ReconcileKind.ORDER } })
        val report = ReconcileReport(cases)
        assertFalse(report.allClear)
        assertTrue(report.message().contains("顺序不同"))
    }
}
