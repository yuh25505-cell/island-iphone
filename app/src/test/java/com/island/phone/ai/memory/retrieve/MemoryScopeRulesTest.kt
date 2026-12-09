package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.data.db.memory.MemoryAccessGrantEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryScopeRulesTest {

    private fun record(
        id: Long,
        ownerScope: Int,
        ownerId: Long,
        status: Int = MemoryStatus.ACTIVE,
        visibility: Int = MemoryVisibility.PRIVATE,
        sourceApp: String = "chat",
        sourceType: String = "chat",
    ) = MemoryRecordEntity(
        id = id,
        ownerScope = ownerScope,
        ownerId = ownerId,
        visibility = visibility,
        sourceApp = sourceApp,
        sourceType = sourceType,
        recordedAt = 1L,
        updatedAt = 1L,
        timePrecision = TimePrecision.DAY,
        timezone = "UTC",
        content = "c" + id,
        summary = "s" + id,
        importance = 3,
        confidence = 0.9,
        memoryType = MemoryType.EVENT,
        status = status,
        contentHash = "h" + id,
    )

    private fun grant(
        ownerScope: Int,
        ownerId: Long,
        readerId: Long,
        apps: List<String> = emptyList(),
        scenes: List<String> = emptyList(),
    ) = MemoryAccessGrantEntity(
        ownerScope = ownerScope,
        ownerId = ownerId,
        readerScope = MemoryOwnerScope.CHARACTER,
        readerId = readerId,
        apps = MemoryListCodec.encode(apps),
        scenes = MemoryListCodec.encode(scenes),
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun chatScope(characterId: Long, vararg extra: Pair<String, Long?>): MemoryReadScope {
        val map = extra.toMap()
        return MemoryReadScope(
            appId = "chat",
            sceneId = "private_chat",
            characterId = characterId,
            userPersonaId = map["persona"],
            relationshipId = map["relation"],
            timelineId = map["timeline"],
        )
    }

    private fun canRead(scope: MemoryReadScope, grants: List<MemoryAccessGrantEntity>, r: MemoryRecordEntity): Boolean =
        MemoryScopeRules.allows(scope, MemoryScopeRules.resolve(scope, grants), r)

    @Test
    fun aCharactersPrivateMemoryIsNotReadableForAnotherCharacter() {
        val a = record(1, MemoryOwnerScope.CHARACTER, 10)
        assertTrue(canRead(chatScope(10), emptyList(), a))
        assertFalse(canRead(chatScope(20), emptyList(), a))
    }

    @Test
    fun noGrantCanOpenAnotherCharactersPrivateMemory() {
        val a = record(1, MemoryOwnerScope.CHARACTER, 10)
        val grants = listOf(grant(MemoryOwnerScope.CHARACTER, 10, readerId = 20, apps = listOf("chat")))
        val resolution = MemoryScopeRules.resolve(chatScope(20), grants)
        assertFalse(MemoryScopeRules.allows(chatScope(20), resolution, a))
        assertEquals(1, resolution.denied.size)
    }

    @Test
    fun groupMemoryIsReadableInThatGroupButNotInAMembersPrivateChat() {
        val g = record(2, MemoryOwnerScope.GROUP, 5)
        val groupScope = MemoryReadScope(appId = "chat", sceneId = "group_chat", groupId = 5)
        assertTrue(canRead(groupScope, emptyList(), g))
        assertFalse(canRead(chatScope(10), emptyList(), g))
    }

    @Test
    fun groupSceneDoesNotReadMembersPrivateMemoryOrGrants() {
        val own = record(1, MemoryOwnerScope.CHARACTER, 10)
        val rel = record(3, MemoryOwnerScope.RELATION, 7)
        val scope = MemoryReadScope(appId = "chat", sceneId = "group_chat", characterId = 10, groupId = 5, relationshipId = 7)
        val grants = listOf(grant(MemoryOwnerScope.RELATION, 7, readerId = 10, apps = listOf("chat")))
        assertFalse(canRead(scope, grants, own))
        assertFalse(canRead(scope, grants, rel))
    }

    @Test
    fun grantOpensGroupMemoryOnlyForTheListedAppOrScene() {
        val g = record(2, MemoryOwnerScope.GROUP, 5)
        val scope = chatScope(10)
        assertTrue(canRead(scope, listOf(grant(MemoryOwnerScope.GROUP, 5, 10, scenes = listOf("private_chat"))), g))
        assertTrue(canRead(scope, listOf(grant(MemoryOwnerScope.GROUP, 5, 10, apps = listOf("chat"))), g))
        assertFalse(canRead(scope, listOf(grant(MemoryOwnerScope.GROUP, 5, 10, scenes = listOf("encounter"))), g))
        assertFalse(canRead(scope, listOf(grant(MemoryOwnerScope.GROUP, 5, 10)), g))
    }

    @Test
    fun aGrantForAnotherReaderDoesNotApply() {
        val g = record(2, MemoryOwnerScope.GROUP, 5)
        assertFalse(canRead(chatScope(10), listOf(grant(MemoryOwnerScope.GROUP, 5, readerId = 99, apps = listOf("chat"))), g))
    }

    @Test
    fun relationMemoryNeedsAGrantAndTheMatchingRelation() {
        val rel = record(3, MemoryOwnerScope.RELATION, 7)
        val grants = listOf(grant(MemoryOwnerScope.RELATION, 7, 10, apps = listOf("chat")))
        assertFalse(canRead(chatScope(10, "relation" to 7L), emptyList(), rel))
        assertTrue(canRead(chatScope(10, "relation" to 7L), grants, rel))
        assertFalse(canRead(chatScope(10, "relation" to 8L), grants, rel))
        assertFalse(canRead(chatScope(10), grants, rel))
    }

    @Test
    fun userProfileMemoryNeedsAGrantAndTheCurrentPersona() {
        val profile = record(4, MemoryOwnerScope.USER, 3)
        val grants = listOf(grant(MemoryOwnerScope.USER, 3, 10, scenes = listOf("private_chat")))
        assertFalse(canRead(chatScope(10, "persona" to 3L), emptyList(), profile))
        assertTrue(canRead(chatScope(10, "persona" to 3L), grants, profile))
        assertFalse(canRead(chatScope(10, "persona" to 4L), grants, profile))
    }

    @Test
    fun timelineMemoryIsOnlyReadableInItsOwnLine() {
        val t = record(5, MemoryOwnerScope.TIMELINE, 9)
        assertTrue(canRead(chatScope(10, "timeline" to 9L), emptyList(), t))
        assertFalse(canRead(chatScope(10, "timeline" to 8L), emptyList(), t))
        assertFalse(canRead(chatScope(10), emptyList(), t))
        val grants = listOf(grant(MemoryOwnerScope.TIMELINE, 9, 10, apps = listOf("chat")))
        assertFalse(canRead(chatScope(10), grants, t))
    }

    @Test
    fun skitMemoriesAreNeverReadable() {
        val skit = record(6, MemoryOwnerScope.CHARACTER, 10, sourceType = "dream_theater")
        assertFalse(canRead(chatScope(10), emptyList(), skit))
    }

    @Test
    fun onlyActiveMemoriesAreReadableUnlessStatusesAreWidened() {
        val old = record(7, MemoryOwnerScope.CHARACTER, 10, status = MemoryStatus.SUPERSEDED)
        val pending = record(8, MemoryOwnerScope.CHARACTER, 10, status = MemoryStatus.PENDING)
        assertFalse(canRead(chatScope(10), emptyList(), old))
        assertFalse(canRead(chatScope(10), emptyList(), pending))
        val wide = chatScope(10).copy(statuses = listOf(MemoryStatus.ACTIVE, MemoryStatus.SUPERSEDED))
        assertTrue(canRead(wide, emptyList(), old))
        assertFalse(canRead(wide, emptyList(), pending))
    }

    @Test
    fun appScopedMemoryIsOnlyReadableInItsOwnApp() {
        val m = record(9, MemoryOwnerScope.CHARACTER, 10, visibility = MemoryVisibility.APP_SCOPED, sourceApp = "forum")
        assertFalse(canRead(chatScope(10), emptyList(), m))
        val forum = MemoryReadScope(appId = "forum", sceneId = "forum_post", characterId = 10)
        assertTrue(canRead(forum, emptyList(), m))
    }

    @Test
    fun denyReasonIsEmptyWhenReadable() {
        val a = record(1, MemoryOwnerScope.CHARACTER, 10)
        val scope = chatScope(10)
        assertNull(MemoryScopeRules.denyReason(scope, MemoryScopeRules.resolve(scope, emptyList()), a))
    }
}
