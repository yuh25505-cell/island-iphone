package com.island.phone.ai.context

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 读取那边和分场景表对着：没有条目接的块就不读，免得白读
class ContextScenesTest {

    private fun applies(kind: ContextBlockKind, scene: String, task: String) =
        ContextScenes.applies(kind, scene, task)

    @Test
    fun chatReadsEverythingItHasAnItemFor() {
        listOf(
            ContextBlockKind.CURRENT_STATE,
            ContextBlockKind.TIME_AND_LAST_TALK,
            ContextBlockKind.INNER_DRIVE,
            ContextBlockKind.APP_DATA,
            ContextBlockKind.PLANS_AND_REMINDERS,
            ContextBlockKind.SUMMARY_MEMORY,
        ).forEach { assertTrue(it.name, applies(it, "chat", "chat")) }
    }

    @Test
    fun meetDoesNotReadTheCharacterStateButReadsTimeDriveLinksAndPlans() {
        assertFalse(applies(ContextBlockKind.CURRENT_STATE, "meet", "encounter"))
        listOf(
            ContextBlockKind.TIME_AND_LAST_TALK,
            ContextBlockKind.INNER_DRIVE,
            ContextBlockKind.APP_DATA,
            ContextBlockKind.PLANS_AND_REMINDERS,
            ContextBlockKind.SUMMARY_MEMORY,
        ).forEach { assertTrue(it.name, applies(it, "meet", "encounter")) }
    }

    @Test
    fun dreamReadsNoTimeStateDriveLinksOrPlansButStillReadsMemory() {
        listOf(
            ContextBlockKind.CURRENT_STATE,
            ContextBlockKind.TIME_AND_LAST_TALK,
            ContextBlockKind.INNER_DRIVE,
            ContextBlockKind.APP_DATA,
            ContextBlockKind.PLANS_AND_REMINDERS,
        ).forEach { assertFalse(it.name, applies(it, "dream", "dream")) }
        assertTrue(applies(ContextBlockKind.SUMMARY_MEMORY, "dream", "dream"))
        assertTrue(applies(ContextBlockKind.CHARACTER, "dream", "dream"))
    }

    @Test
    fun theaterReadsNoMemoryAndSummaryToolsOnlyReadProfilesAndTheHighestWorldbook() {
        assertFalse(applies(ContextBlockKind.SUMMARY_MEMORY, "dream", "dream_theater"))
        assertFalse(applies(ContextBlockKind.VECTOR_MEMORY, "dream", "dream_theater"))
        listOf(
            ContextBlockKind.CURRENT_STATE,
            ContextBlockKind.TIME_AND_LAST_TALK,
            ContextBlockKind.INNER_DRIVE,
            ContextBlockKind.SUMMARY_MEMORY,
            ContextBlockKind.WORLDBOOK_BEFORE,
        ).forEach { assertFalse(it.name, applies(it, "memory_summary", "chat_summary")) }
        listOf(
            ContextBlockKind.CHARACTER,
            ContextBlockKind.USER_PERSONA,
            ContextBlockKind.WORLDBOOK_HIGHEST,
        ).forEach { assertTrue(it.name, applies(it, "memory_summary", "chat_summary")) }
    }
}
