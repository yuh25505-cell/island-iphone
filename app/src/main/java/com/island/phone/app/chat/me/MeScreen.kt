package com.island.phone.app.chat.me

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatCard
import com.island.phone.app.chat.ChatEmptyState
import com.island.phone.app.chat.ChatLinkRow
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.PersonaEntity

// 「我」标签（参照苹果「我的」名片页）：居中的大头像加名字（正在使用的人设），点一下进我的人设列表；
// 下面一张圆角卡片里一行「我的人设」，再下面一张卡片里一行「表情包」（P9-1d），再下面一张卡片里一行「钱包」（P9-1e）。
// 一个人设都没有时只显示创建按钮
@Composable
fun MeScreen(
    onOpenPersonas: () -> Unit,
    onNewPersona: () -> Unit,
    onOpenStickers: () -> Unit = {},
    onOpenWallet: () -> Unit = {},
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val revision = ChatRevision.personas.intValue
    var current by remember { mutableStateOf<PersonaEntity?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(revision) {
        current = app.personaRepository.current()
        loaded = true
    }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_tab_me),
            largeTitle = true,
            bottomInset = false,
        ) {
            val item = current
            if (loaded && item == null) {
                ChatEmptyState(
                    buttonText = stringResource(R.string.chat_new_persona),
                    onClick = onNewPersona,
                )
            } else if (item != null) {
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onOpenPersonas,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 104.dp)
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = item.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp),
                        style = TextStyle(
                            color = colors.label,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        ),
                    )
                }
                Spacer(Modifier.height(28.dp))
                ChatCard {
                    ChatLinkRow(
                        title = stringResource(R.string.chat_persona_title),
                        onClick = onOpenPersonas,
                    )
                }
                Spacer(Modifier.height(20.dp))
                ChatCard {
                    ChatLinkRow(
                        title = stringResource(R.string.sticker_title),
                        onClick = onOpenStickers,
                    )
                }
                Spacer(Modifier.height(20.dp))
                ChatCard {
                    ChatLinkRow(
                        title = stringResource(R.string.wallet_title),
                        onClick = onOpenWallet,
                    )
                }
            }
        }
    }
}
