package com.island.phone.app.chat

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
import com.island.phone.core.theme.IslandTheme

// 聊天 App：底部标签栏现在只有「联系人」「我」两个。「消息」等后面的步骤再加到最前面。
@Composable
fun ChatApp(
    onNewCharacter: (isNpc: Boolean) -> Unit,
    onOpenContact: (Long) -> Unit,
    onOpenPersonas: () -> Unit,
    onNewPersona: () -> Unit,
) {
    val colors = IslandTheme.colors
    var tab by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == 0) {
                ContactsScreen(onNewCharacter = onNewCharacter, onOpenContact = onOpenContact)
            } else {
                MeScreen(onOpenPersonas = onOpenPersonas, onNewPersona = onNewPersona)
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
        ChatTabBar(
            selected = tab,
            contactsText = stringResource(R.string.chat_tab_contacts),
            meText = stringResource(R.string.chat_tab_me),
            onSelect = { tab = it },
        )
    }
}
