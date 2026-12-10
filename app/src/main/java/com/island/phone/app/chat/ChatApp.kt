package com.island.phone.app.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.island.phone.R
import com.island.phone.app.chat.contacts.ContactsScreen
import com.island.phone.app.chat.me.MeScreen
import com.island.phone.app.chat.messages.MessagesScreen
import com.island.phone.app.chat.sticker.StickerManagerScreen
import com.island.phone.core.theme.IslandTheme

// 聊天 App：底部标签栏三个：「消息」「联系人」「我」，从左到右。
// 点一行会话进对话页，对话页在 P9-1b 做，所以 onOpenConversation 暂时默认什么都不做。
// 「我」里的「表情包」打开管理页，从右边推进来盖在整个聊天 App 上（P9-1d）
@Composable
fun ChatApp(
    onNewCharacter: (isNpc: Boolean) -> Unit,
    onOpenContact: (Long) -> Unit,
    onOpenPersonas: () -> Unit,
    onNewPersona: () -> Unit,
    onOpenConversation: (Long) -> Unit = {},
) {
    val colors = IslandTheme.colors
    var tab by rememberSaveable { mutableStateOf(0) }
    var stickersOpen by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(colors.groupedBackground)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> MessagesScreen(
                        onNewCharacter = { onNewCharacter(false) },
                        onOpenConversation = onOpenConversation,
                    )
                    1 -> ContactsScreen(onNewCharacter = onNewCharacter, onOpenContact = onOpenContact)
                    else -> MeScreen(
                        onOpenPersonas = onOpenPersonas,
                        onNewPersona = onNewPersona,
                        onOpenStickers = { stickersOpen = true },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            ChatTabBar(
                selected = tab,
                messagesText = stringResource(R.string.chat_tab_messages),
                contactsText = stringResource(R.string.chat_tab_contacts),
                meText = stringResource(R.string.chat_tab_me),
                onSelect = { tab = it },
            )
        }
        AnimatedVisibility(
            visible = stickersOpen,
            enter = slideInHorizontally(tween(300)) { it },
            exit = slideOutHorizontally(tween(250)) { it },
        ) {
            StickerManagerScreen(onClose = { stickersOpen = false })
        }
    }
}
