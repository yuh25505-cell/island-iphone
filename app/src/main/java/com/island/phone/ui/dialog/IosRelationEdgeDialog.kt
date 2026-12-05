package com.island.phone.ui.dialog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 一个方向的关系：文字、类型（数字，对应关系类型列表的位置）、是否虚线
@Immutable
data class RelationEdgeDraft(
    val label: String,
    val type: Int,
    val dashed: Boolean,
)

// 编辑一对人的关系：屏幕居中的弹窗，上下两块分别是「甲对乙」和「乙对甲」，各自填文字、选类型、选是否虚线。
// 保存时两个方向一起交给调用方；两个方向都是空、普通、实线就等于没有这段关系。
@Composable
fun IosRelationEdgeDialog(
    visible: Boolean,
    title: String,
    forwardTitle: String,
    backwardTitle: String,
    forward: RelationEdgeDraft,
    backward: RelationEdgeDraft,
    typeNames: List<String>,
    typeColors: List<Color>,
    dashedText: String,
    saveText: String,
    deleteText: String,
    cancelText: String,
    maxLength: Int,
    canDelete: Boolean,
    onSave: (RelationEdgeDraft, RelationEdgeDraft) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IslandTheme.colors
    val focus = LocalFocusManager.current
    var forwardLabel by remember { mutableStateOf(forward.label) }
    var forwardType by remember { mutableStateOf(forward.type) }
    var forwardDashed by remember { mutableStateOf(forward.dashed) }
    var backwardLabel by remember { mutableStateOf(backward.label) }
    var backwardType by remember { mutableStateOf(backward.type) }
    var backwardDashed by remember { mutableStateOf(backward.dashed) }
    val dismiss: () -> Unit = {
        focus.clearFocus()
        onDismiss()
    }

    LaunchedEffect(visible) {
        if (visible) {
            forwardLabel = forward.label
            forwardType = forward.type
            forwardDashed = forward.dashed
            backwardLabel = backward.label
            backwardType = backward.type
            backwardDashed = backward.dashed
        }
    }
    BackHandler(enabled = visible, onBack = dismiss)

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(250)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = dismiss,
                    ),
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(250)) + scaleIn(tween(250), initialScale = 1.1f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .width(300.dp)
                        .heightIn(max = 540.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 14.dp, start = 16.dp, end = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                color = colors.label,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }

                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        RelationEdgeBlock(
                            title = forwardTitle,
                            label = forwardLabel,
                            onLabel = { forwardLabel = it.take(maxLength) },
                            type = forwardType,
                            onType = { forwardType = it },
                            dashed = forwardDashed,
                            onDashed = { forwardDashed = it },
                            typeNames = typeNames,
                            typeColors = typeColors,
                            dashedText = dashedText,
                        )
                        Spacer(Modifier.height(16.dp))
                        RelationEdgeBlock(
                            title = backwardTitle,
                            label = backwardLabel,
                            onLabel = { backwardLabel = it.take(maxLength) },
                            type = backwardType,
                            onType = { backwardType = it },
                            dashed = backwardDashed,
                            onDashed = { backwardDashed = it },
                            typeNames = typeNames,
                            typeColors = typeColors,
                            dashedText = dashedText,
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    RelationDialogDivider()
                    RelationDialogButton(
                        text = saveText,
                        color = colors.accent,
                        bold = true,
                        onClick = {
                            focus.clearFocus()
                            onSave(
                                RelationEdgeDraft(forwardLabel.trim(), forwardType, forwardDashed),
                                RelationEdgeDraft(backwardLabel.trim(), backwardType, backwardDashed),
                            )
                        },
                    )
                    if (canDelete) {
                        RelationDialogDivider()
                        RelationDialogButton(
                            text = deleteText,
                            color = colors.red,
                            bold = false,
                            onClick = {
                                focus.clearFocus()
                                onDelete()
                            },
                        )
                    }
                    RelationDialogDivider()
                    RelationDialogButton(text = cancelText, color = colors.accent, bold = false, onClick = dismiss)
                }
            }
        }
    }
}

// 一个方向的编辑块：标题、文字框、类型和虚线选择
@Composable
private fun RelationEdgeBlock(
    title: String,
    label: String,
    onLabel: (String) -> Unit,
    type: Int,
    onType: (Int) -> Unit,
    dashed: Boolean,
    onDashed: (Boolean) -> Unit,
    typeNames: List<String>,
    typeColors: List<Color>,
    dashedText: String,
) {
    val colors = IslandTheme.colors
    BasicText(
        text = title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
    )
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.tertiaryBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        BasicTextField(
            value = label,
            onValueChange = onLabel,
            textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp, max = 100.dp),
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        typeNames.forEachIndexed { index, name ->
            RelationChip(
                text = name,
                color = typeColors.getOrElse(index) { colors.gray },
                selected = type == index,
                dot = true,
                onClick = { onType(index) },
            )
        }
        RelationChip(
            text = dashedText,
            color = colors.label,
            selected = dashed,
            dot = false,
            onClick = { onDashed(!dashed) },
        )
    }
}

@Composable
private fun RelationChip(
    text: String,
    color: Color,
    selected: Boolean,
    dot: Boolean,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val shape = RoundedCornerShape(15.dp)
    Row(
        Modifier
            .height(30.dp)
            .clip(shape)
            .background(if (selected) color.copy(alpha = 0.18f) else colors.fill)
            .then(if (selected) Modifier.border(1.5.dp, color, shape) else Modifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = colors.label, fontSize = 14.sp),
        )
    }
}

@Composable
private fun RelationDialogDivider() {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
}

@Composable
private fun RelationDialogButton(
    text: String,
    color: Color,
    bold: Boolean,
    onClick: () -> Unit,
) {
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
        BasicText(
            text = text,
            style = TextStyle(
                color = color,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}
