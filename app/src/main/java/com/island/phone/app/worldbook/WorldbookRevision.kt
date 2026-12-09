package com.island.phone.app.worldbook

import androidx.compose.runtime.mutableIntStateOf

// 详情页、首页改了世界书以后加一，首页和挂载页看到数字变了就重新读一遍
object WorldbookRevision {
    val value = mutableIntStateOf(0)

    fun bump() {
        value.intValue = value.intValue + 1
    }
}
