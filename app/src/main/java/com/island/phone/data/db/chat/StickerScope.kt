package com.island.phone.data.db.chat

import com.island.phone.data.db.sticker.StickerEntity

// 这个会话里角色能发哪些表情包
object StickerScopeMode {
    // 表情包库里的全部都能发（默认）
    const val ALL = 0

    // 只能发选中的分组里的
    const val GROUPS = 1

    // 不发表情包
    const val NONE = 2
}

// groupIds 里的 0 表示「未分组」
data class StickerScope(
    val mode: Int = StickerScopeMode.ALL,
    val groupIds: Set<Long> = emptySet(),
) {
    // 有限制（不是「全部都能发」）
    val limited: Boolean get() = mode != StickerScopeMode.ALL

    fun allows(sticker: StickerEntity): Boolean = when (mode) {
        StickerScopeMode.NONE -> false
        StickerScopeMode.GROUPS -> sticker.groupId in groupIds
        else -> true
    }

    fun encodeGroups(): String = groupIds.sorted().joinToString(",")

    companion object {
        // 没有设置行（或读不到）就是默认：全部都能发
        fun of(settings: ChatSettingsEntity?): StickerScope {
            if (settings == null) return StickerScope()
            val mode = settings.stickerMode.takeIf {
                it == StickerScopeMode.GROUPS || it == StickerScopeMode.NONE
            } ?: StickerScopeMode.ALL
            return StickerScope(mode, decodeGroups(settings.stickerGroups))
        }

        fun decodeGroups(text: String): Set<Long> =
            text.split(",").mapNotNull { it.trim().toLongOrNull() }.toSet()
    }
}
