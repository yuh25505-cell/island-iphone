package com.island.phone.app.chat

import androidx.compose.runtime.mutableIntStateOf

// 角色数据有变化时加一（新建、编辑、删除后），联系人列表和详情页看到数字变了就重新读
object ChatRevision {
    val characters = mutableIntStateOf(0)

    // 我的人设有变化时加一（新建、编辑、切换、删除后）
    val personas = mutableIntStateOf(0)

    // 会话有变化时加一（发起、置顶、删除、来了新消息后），消息列表看到数字变了就重新读
    val conversations = mutableIntStateOf(0)

    fun bumpCharacters() {
        characters.intValue += 1
    }

    fun bumpPersonas() {
        personas.intValue += 1
        // 删掉人设会连带删掉它的关系设定，关系页也要刷新
        characters.intValue += 1
    }

    fun bumpConversations() {
        conversations.intValue += 1
    }
}
