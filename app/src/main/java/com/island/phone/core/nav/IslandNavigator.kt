package com.island.phone.core.nav

import androidx.compose.runtime.mutableStateListOf

class IslandNavigator(start: Route) {
    val stack = mutableStateListOf(start)

    val canPop: Boolean get() = stack.size > 1

    fun push(route: Route) {
        if (stack.last() == route) return
        stack.add(route)
    }

    fun pop() {
        if (canPop) stack.removeAt(stack.lastIndex)
    }

    // 点消息通知直达某个对话：返回时回到聊天列表；别的没做完的页面留在下面不动
    fun openConversation(id: Long) {
        if ((stack.last() as? Route.ChatConversation)?.id == id) return
        stack.removeAll { it is Route.ChatConversation }
        if (stack.none { it == Route.Chat }) stack.add(Route.Chat)
        stack.add(Route.ChatConversation(id))
    }
}
