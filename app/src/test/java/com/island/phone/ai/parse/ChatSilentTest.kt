package com.island.phone.ai.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSilentTest {

    private fun priv(scene: ChatScene = ChatScene.PRIVATE) = ChatContext.single(scene, "阿远", "小周")

    private val group = ChatContext.group("小周", listOf("小林", "阿周"))

    private fun messages(r: ParseOutcome<List<ChatMessage>>): List<ChatMessage> = when (r) {
        is ParseOutcome.Ok -> r.value
        is ParseOutcome.Failed -> throw AssertionError("应该成功，却失败了：${r.reason} ${r.detail}")
    }

    private fun failReason(r: ParseOutcome<List<ChatMessage>>): FailReason = when (r) {
        is ParseOutcome.Ok -> throw AssertionError("应该失败，却成功了")
        is ParseOutcome.Failed -> r.reason
    }

    @Test
    fun silentWithThoughtIsAccepted() {
        val r = ChatArrayParser.parse("""[{"type":"silent","thought":"看到了，但不知道怎么接"}]""", priv())
        val list = messages(r)
        assertEquals(listOf<ChatMessage>(SilentRead("阿远", "看到了，但不知道怎么接")), list)
    }

    @Test
    fun wrappedAndAliasedSilentIsAccepted() {
        val r = ChatArrayParser.parse("""{"messages":[{"type":"已读不回","thought":"先晾一会儿"}]}""", priv())
        assertEquals(listOf<ChatMessage>(SilentRead("阿远", "先晾一会儿")), messages(r))
    }

    @Test
    fun emptyArrayInPrivateChatIsAFailure() {
        assertEquals(FailReason.NO_THOUGHT, failReason(ChatArrayParser.parse("[]", priv())))
    }

    @Test
    fun emptyArrayInGroupChatIsAFailure() {
        assertEquals(FailReason.NO_THOUGHT, failReason(ChatArrayParser.parse("[]", group)))
    }

    @Test
    fun emptyArrayInOtherScenesIsAlsoAFailure() {
        assertEquals(FailReason.EMPTY, failReason(ChatArrayParser.parse("[]", priv(ChatScene.PROACTIVE))))
    }

    @Test
    fun silentTypeIsNotAcceptedInOtherScenes() {
        val r = ChatArrayParser.parse("""[{"type":"silent","thought":"先不回"}]""", priv(ChatScene.PROACTIVE))
        assertTrue(r is ParseOutcome.Failed || messages(r).none { it is SilentRead })
    }

    @Test
    fun silentWithoutThoughtIsAFailure() {
        assertEquals(
            FailReason.NO_THOUGHT,
            failReason(ChatArrayParser.parse("""[{"type":"silent"}]""", priv())),
        )
        assertEquals(
            FailReason.NO_THOUGHT,
            failReason(ChatArrayParser.parse("""[{"type":"silent","thought":"  "}]""", priv())),
        )
    }

    @Test
    fun repliedMessagesWinOverSilent() {
        val r = ChatArrayParser.parse("""[{"type":"silent","thought":"想想"},"在吗"]""", priv())
        assertEquals(listOf<ChatMessage>(ChatMessage.Text("阿远", "在吗")), messages(r))
        assertTrue((r as ParseOutcome.Ok<*>).rescued)
        assertEquals(1, r.dropped)
    }

    @Test
    fun groupSilentNeedsAMemberName() {
        val ok = ChatArrayParser.parse("""[{"from":"阿周","type":"silent","thought":"先不回"}]""", group)
        assertEquals(listOf<ChatMessage>(SilentRead("阿周", "先不回")), messages(ok))

        val stranger = ChatArrayParser.parse("""[{"from":"路人","type":"silent","thought":"先不回"}]""", group)
        assertEquals(FailReason.NO_THOUGHT, failReason(stranger))

        val noName = ChatArrayParser.parse("""[{"type":"silent","thought":"先不回"}]""", group)
        assertEquals(FailReason.NO_THOUGHT, failReason(noName))
    }

    @Test
    fun silentWrittenAsUserIsNotAccepted() {
        val r = ChatArrayParser.parse("""[{"from":"小周","type":"silent","thought":"不回了"}]""", priv())
        assertEquals(FailReason.NO_THOUGHT, failReason(r))
    }

    @Test
    fun onlyTheFirstSilentIsKept() {
        val r = ChatArrayParser.parse(
            """[{"type":"silent","thought":"第一句"},{"type":"silent","thought":"第二句"}]""",
            priv(),
        )
        assertEquals(listOf<ChatMessage>(SilentRead("阿远", "第一句")), messages(r))
    }

    @Test
    fun normalRepliesAreNotAffected() {
        val r = ChatArrayParser.parse("""["我到了","你在哪?"]""", priv())
        assertEquals(
            listOf<ChatMessage>(ChatMessage.Text("阿远", "我到了"), ChatMessage.Text("阿远", "你在哪?")),
            messages(r),
        )
    }
}
