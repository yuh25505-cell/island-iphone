package com.island.phone.ai.prompt

import com.island.phone.ai.context.ContextReadResult
import com.island.phone.ai.prompt.check.PromptCheckInput
import com.island.phone.ai.prompt.check.PromptCheckReport
import com.island.phone.ai.prompt.check.PromptChecker
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.WorldbookMountEntity
import java.security.MessageDigest

// 提示词里的一段：一个条目拼出来的文字，或者最后的「本轮原文」。预览页和发送内容页都按这一段一段来显示
data class PromptSegment(
    val itemId: Long,
    val code: String,
    val name: String,
    val text: String,
    val isTask: Boolean = false,
) {
    companion object {
        const val TAIL_CODE = "_tail"
    }
}

// 一次拼装的完整结果：拼好的文字、体检结果、分好的段。
// 「预览」和「真正发出去」都拿这同一个对象，不各拼一遍，所以两边永远逐字相同
class PromptBuild(
    val prompt: OrderedPrompt,
    val report: PromptCheckReport,
    val segments: List<PromptSegment>,
    val receiptRequestId: String?,
) {
    val text: String get() = prompt.text

    // 整段文字的指纹，用来对比预览和真正发出去的是不是同一份
    val hash: String by lazy { PromptHash.sha256(text) }

    val canSend: Boolean get() = report.canSend
}

object PromptHash {
    fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

// 拼装加体检，一步做完。预览和发送都只调这里
object PromptBuilder {

    fun build(
        items: List<PresetItemEntity>,
        read: ContextReadResult,
        taskKey: String?,
        scene: String,
        characterIds: Set<Long>,
        groupId: Long? = null,
        mounts: List<WorldbookMountEntity> = emptyList(),
        context: PromptContext? = null,
        family: ModelFamily? = null,
        stickers: StickerSet = StickerSet.NONE,
        turnInput: String = "",
    ): PromptBuild {
        val prompt = OrderedPromptAssembler.assemble(items, read, taskKey, context, family, stickers, turnInput)
        val report = PromptChecker.check(
            PromptCheckInput(items, read, prompt, scene, taskKey, characterIds, groupId, mounts),
        )
        val names = items.associate { it.id to it.displayName }
        val segments = ArrayList<PromptSegment>()
        for (it in prompt.items) {
            segments.add(PromptSegment(it.itemId, it.stableCode, names[it.itemId] ?: it.stableCode, it.rendered, it.isTask))
        }
        if (prompt.tail.isNotEmpty()) {
            segments.add(PromptSegment(0L, PromptSegment.TAIL_CODE, "本轮原文", prompt.tail, false))
        }
        return PromptBuild(prompt, report, segments, read.receipts.firstOrNull()?.requestId)
    }
}
