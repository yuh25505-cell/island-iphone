package com.island.phone.app.chat

import androidx.compose.runtime.mutableIntStateOf

// 角色数据有变化时加一（新建、编辑、删除后），联系人列表和详情页看到数字变了就重新读
object ChatRevision {
    val characters = mutableIntStateOf(0)

    fun bumpCharacters() {
        characters.intValue += 1
    }
}
