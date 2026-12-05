package com.island.phone.app.chat.me

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatEmptyState
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.settings.SettingsChevron
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.PersonaEntity

// 「我」标签：顶部是正在使用的人设，点一下进我的人设列表；一个人设都没有时只显示创建按钮
@Composable
fun MeScreen(
    onOpenPersonas: () -> Unit,
    onNewPersona: () -> Unit,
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
                SettingsGroup {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpenPersonas,
                            ),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 84.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 60.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    text = item.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(
                                        color = colors.label,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            SettingsChevron()
                        }
                    }
                }
                SettingsGap()
                SettingsGroup {
                    SettingsRow(
                        title = stringResource(R.string.chat_persona_title),
                        divider = false,
                        onClick = onOpenPersonas,
                    )
                }
            }
        }
    }
}
