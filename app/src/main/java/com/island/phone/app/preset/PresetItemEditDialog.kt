package com.island.phone.app.preset

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.ai.prompt.WordVar
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemVersionEntity
import com.island.phone.data.preset.PresetItemEdit
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 提示词正文里能插入的变量：显示名和要插入的文字
private val VARIABLES: List<Pair<String, String>> = buildList {
    add("角色名" to "{{char}}")
    add("我的名字" to "{{user}}")
    WordVar.values().forEach { add("${it.app}·${it.token}" to "{{${it.token}}}") }
    add("表情包清单" to "{{表情包清单}}")
    add("表情包格式" to "{{表情包格式}}")
    add("表情包例子" to "{{表情包例子}}")
}

// 正文框最高 240dp，再长就在框里面上下滚动，不会把整张卡片撑得很长
private val BODY_MAX_HEIGHT = 240.dp

// 条目编辑弹窗（屏幕居中的大卡片，参照苹果「备忘录」的编辑页）：
// 顶上一条固定的「取消」「编辑条目」「完成」，下面可以上下滑：显示名和标题一组；正文框，正文上面右边是「插入变量」；
// 「历史」「恢复该条默认」一组；最下面是红色的「删除条目」。
// 世界书位置条目没有正文，只能改显示名和标题；读取类条目的正文就是「使用说明」，读到的内容由读取流程给，不在这里改
@Composable
fun PresetItemEditDialog(
    visible: Boolean,
    item: PresetItemEntity?,
    history: List<PresetItemVersionEntity>,
    onSave: (PresetItemEdit) -> Unit,
    onRestoreDefault: () -> Unit,
    onRestoreVersion: (Long) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IslandTheme.colors
    val focus = LocalFocusManager.current
    var name by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var varPick by remember { mutableStateOf(false) }
    var historyPick by remember { mutableStateOf(false) }
    var confirmDefault by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(visible, item?.id) {
        if (visible && item != null) {
            name = item.displayName
            title = item.promptTitle
            body = TextFieldValue(item.body)
        }
    }
    val isSlot = item?.contentSource == PresetItemSource.WORLDBOOK_SLOT
    val showBody = item != null && !isSlot
    val canRestore = item != null && !isSlot && item.defaultBody.isNotBlank()
    val bodyLabel = if (item?.contentSource == PresetItemSource.DYNAMIC_READ) "使用说明" else "正文"
    val dismiss: () -> Unit = {
        focus.clearFocus()
        onDismiss()
    }
    val save: () -> Unit = {
        focus.clearFocus()
        if (item != null && name.isNotBlank()) {
            onSave(PresetItemEdit(name, title, if (showBody) body.text else item.body))
        }
    }
    BackHandler(enabled = visible, onBack = dismiss)

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismiss),
            )
        }

        BoxWithConstraints(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            val maxCard = (maxHeight - 32.dp).coerceAtLeast(240.dp)
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(250)) + scaleIn(tween(250), initialScale = 1.1f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .padding(horizontal = 20.dp)
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxCard)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeaderText("取消", false, true, dismiss)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            BasicText(
                                text = "编辑条目",
                                maxLines = 1,
                                style = TextStyle(
                                    color = colors.label,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                ),
                            )
                        }
                        HeaderText("完成", true, name.isNotBlank(), save)
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Column(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.tertiaryBackground),
                        ) {
                            EditLine("显示名", name, { name = it.replace("\n", "").take(40) }, name.isBlank())
                            Box(Modifier.padding(start = 12.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
                            EditLine("标题", title, { title = it.replace("\n", "").take(60) }, false)
                        }
                        if (showBody) {
                            Spacer(Modifier.height(16.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    text = bodyLabel,
                                    modifier = Modifier.weight(1f),
                                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                                )
                                BasicText(
                                    text = "插入变量",
                                    modifier = Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { varPick = true },
                                    style = TextStyle(color = colors.accent, fontSize = 15.sp),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .padding(horizontal = 16.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.tertiaryBackground)
                                    .heightIn(min = 140.dp, max = BODY_MAX_HEIGHT)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                BasicTextField(
                                    value = body,
                                    onValueChange = { body = it.copy(text = it.text.take(30000)) },
                                    textStyle = TextStyle(color = colors.label, fontSize = 16.sp, lineHeight = 22.sp),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 116.dp).padding(12.dp),
                                )
                            }
                        }
                        if (showBody) {
                            Spacer(Modifier.height(16.dp))
                            Column(
                                Modifier
                                    .padding(horizontal = 16.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.tertiaryBackground),
                            ) {
                                ActionRow("历史", colors.label, canRestore) { historyPick = true }
                                if (canRestore) ActionRow("恢复该条默认", colors.label, false) { confirmDefault = true }
                            }
                        }
                        if (item?.deletable == true) {
                            Spacer(Modifier.height(16.dp))
                            Column(
                                Modifier
                                    .padding(horizontal = 16.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.tertiaryBackground),
                            ) {
                                DeleteRow { confirmDelete = true }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = varPick,
            title = "插入变量",
            items = VARIABLES.map { (label, token) ->
                ChoiceItem(label) {
                    varPick = false
                    val sel = body.selection
                    val start = minOf(sel.start, sel.end).coerceIn(0, body.text.length)
                    val end = maxOf(sel.start, sel.end).coerceIn(0, body.text.length)
                    val text = body.text.replaceRange(start, end, token)
                    body = TextFieldValue(text, TextRange(start + token.length))
                }
            },
            cancelText = "取消",
            onDismiss = { varPick = false },
        )

        IosChoiceDialog(
            visible = historyPick,
            title = "历史",
            items = if (history.isEmpty()) {
                listOf(ChoiceItem("还没有历史") { historyPick = false })
            } else {
                history.map { version ->
                    val time = SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(version.savedAt))
                    val head = version.body.replace("\n", " ").take(10)
                    ChoiceItem("$time  $head") {
                        historyPick = false
                        onRestoreVersion(version.id)
                    }
                }
            },
            cancelText = "取消",
            onDismiss = { historyPick = false },
        )

        IosConfirmDialog(
            visible = confirmDefault,
            title = "恢复这一条的默认内容",
            cancelText = "取消",
            confirmText = "恢复",
            destructive = true,
            onConfirm = {
                confirmDefault = false
                onRestoreDefault()
            },
            onDismiss = { confirmDefault = false },
        )

        IosConfirmDialog(
            visible = confirmDelete,
            title = "删除这个条目",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

// 卡片顶上左右两个蓝色文字按钮：取消、完成（完成加粗，显示名空着时变淡不能点）
@Composable
private fun HeaderText(text: String, bold: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .height(50.dp)
            .padding(horizontal = 12.dp)
            .alpha(if (!enabled) 0.4f else if (pressed) 0.5f else 1f)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = colors.accent,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun EditLine(label: String, value: String, onChange: (String) -> Unit, error: Boolean) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            style = TextStyle(color = if (error) colors.red else colors.secondaryLabel, fontSize = 17.sp),
        )
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = if (error) colors.red else colors.label, fontSize = 17.sp),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.weight(1f),
        )
    }
}

// 一行点击项：左边文字、右边箭头，divider 为真时下面画一条细线
@Composable
private fun ActionRow(text: String, color: Color, divider: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val chevron = colors.tertiaryLabel
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = text, modifier = Modifier.weight(1f), maxLines = 1, style = TextStyle(color = color, fontSize = 17.sp))
            Canvas(Modifier.size(width = 8.dp, height = 13.dp)) {
                val w = 2.dp.toPx()
                val p = Path().apply {
                    moveTo(w / 2f, w / 2f)
                    lineTo(size.width - w / 2f, size.height / 2f)
                    lineTo(w / 2f, size.height - w / 2f)
                }
                drawPath(p, chevron, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
private fun DeleteRow(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = "删除条目", style = TextStyle(color = colors.red, fontSize = 17.sp))
    }
}
