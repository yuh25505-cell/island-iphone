package com.island.phone.data.sticker

import androidx.compose.runtime.mutableIntStateOf

// 表情包有变化（新增、改名、移动、删除、导入）就加一，用到表情包的页面看到数字变了就重新读
object StickerRevision {
    val value = mutableIntStateOf(0)

    fun bump() {
        value.intValue = value.intValue + 1
    }
}
