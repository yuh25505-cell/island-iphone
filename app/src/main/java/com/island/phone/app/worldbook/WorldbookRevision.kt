package com.island.phone.app.worldbook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// 详情页改了世界书以后加一，首页看到数字变了就重新读一遍
object WorldbookRevision {
    val value = mutableIntStateOf(0)

    fun bump() {
        value.intValue = value.intValue + 1
    }
}

// 从「使用情况」点一行要跳到挂载页时，把要落在哪个场景、哪个对象先记在这里
class WorldbookMountHint(val scene: String, val ownerType: Int, val ownerId: Long)

object WorldbookNavHint {
    var pending by mutableStateOf<WorldbookMountHint?>(null)
}
