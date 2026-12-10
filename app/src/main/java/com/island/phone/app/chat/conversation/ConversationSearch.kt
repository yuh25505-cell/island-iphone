package com.island.phone.app.chat.conversation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.SenderType
import com.island.phone.data.repo.ChatMessageRepository
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 搜索聊天记录（P9-1b 第三批）：盖在对话页上面的一整页，上面一个搜索框加「取消」，下面是匹配的消息列表。
// 点一行回到对话页，跳到那条消息并让它闪一下
@Composable
fun ConversationSearchOverlay(
    visible: Boolean,
    conversationId: Long,
    name: String,
    avatarPath: String,
    repo: ChatMessageRepository,
    onClose: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val colors = IslandTheme.colors
    var query by remember(visible) { mutableStateOf("") }
    var results by remember(visible) { mutableStateOf<List<MessageEntity>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val meText = stringResource(R.string.chat_conv_quote_me)

    LaunchedEffect(visible) {
        if (visible) {
            delay(80)
            runCatching { focus.requestFocus() }
        }
    }
    LaunchedEffect(visible, query) {
        if (!visible) return@LaunchedEffect
        if (query.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(200)
        results = runCatching { repo.search(conversationId, query, RESULT_LIMIT) }.getOrDefault(emptyList())
    }
    BackHandler(enabled = visible) { onClose() }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(150)),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .pointerInput(Unit) { detectTapGestures { } }
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val fieldShape = RoundedCornerShape(10.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp)
                        .clip(fieldShape)
                        .background(colors.gray5)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                BasicText(
                    text = stringResource(R.string.chat_cancel),
                    modifier = Modifier
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    style = TextStyle(color = colors.accent, fontSize = 17.sp),
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(results, key = { it.id }) { m ->
                    SearchRow(
                        message = m,
                        query = query,
                        title = if (m.senderType == SenderType.USER) meText else name,
                        avatarPath = if (m.senderType == SenderType.USER) "" else avatarPath,
                        onClick = { onPick(m.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchRow(message: MessageEntity, query: String, title: String, avatarPath: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(source = avatarPath, name = title, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BasicText(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        text = timeText(message.createdAt),
                        maxLines = 1,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = highlighted(message.content, query, colors.accent),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 68.dp).height(0.5.dp).background(colors.separator))
    }
}

// 一句话：从第一处命中前面一点开始截，命中的字用主题色加粗
private fun highlighted(content: String, query: String, color: androidx.compose.ui.graphics.Color): AnnotatedString {
    val flat = content.replace('\n', ' ')
    val needle = query.trim()
    val ranges = ArrayList<IntRange>()
    fun collect(word: String) {
        if (word.isEmpty()) return
        var from = 0
        while (true) {
            val at = flat.indexOf(word, from, ignoreCase = true)
            if (at < 0) break
            ranges.add(at until at + word.length)
            from = at + word.length
        }
    }
    collect(needle)
    if (ranges.isEmpty()) CjkBigramTokenizer.tokens(needle).distinct().forEach { collect(it) }
    val first = ranges.minOfOrNull { it.first } ?: 0
    val start = (first - LEAD).coerceAtLeast(0)
    val prefix = if (start > 0) "…" else ""
    val text = prefix + flat.substring(start)
    val shift = prefix.length - start
    return buildAnnotatedString {
        append(text)
        ranges.forEach { r ->
            val from = r.first + shift
            val to = r.last + 1 + shift
            if (from >= 0 && to <= text.length) {
                addStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold), from, to)
            }
        }
    }
}

@Composable
private fun timeText(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val moment = Instant.ofEpochMilli(millis).atZone(zone)
    val day = moment.toLocalDate()
    val today = LocalDate.now(zone)
    val hm = "%02d:%02d".format(moment.hour, moment.minute)
    return when {
        day == today -> hm
        day.year == today.year -> stringResource(R.string.chat_conv_date, day.monthValue, day.dayOfMonth, hm)
        else -> stringResource(R.string.chat_conv_date_year, day.year, day.monthValue, day.dayOfMonth, hm)
    }
}

private const val RESULT_LIMIT = 100
private const val LEAD = 10
