package com.island.phone.ui.dialog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.memory.TimePrecision
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

// 苹果样式的居中日期弹窗：上面选精度（年、月、日、时间），下面几行加减按钮调数字。
// 选到哪一档精度，就只显示到那一档，不会写出比选的更细的时间
@Composable
fun IosDateDialog(
    visible: Boolean,
    title: String,
    initialMillis: Long?,
    initialPrecision: Int,
    cancelText: String,
    confirmText: String,
    onConfirm: (Long, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IslandTheme.colors
    BackHandler(enabled = visible, onBack = onDismiss)

    val base = remember(initialMillis, visible) {
        LocalDateTime.ofInstant(
            Instant.ofEpochMilli(initialMillis ?: System.currentTimeMillis()),
            ZoneId.systemDefault(),
        )
    }
    var precision by remember(base, initialPrecision) {
        mutableStateOf(
            when (initialPrecision) {
                TimePrecision.YEAR, TimePrecision.MONTH, TimePrecision.DAY, TimePrecision.MINUTE -> initialPrecision
                TimePrecision.SECOND -> TimePrecision.MINUTE
                else -> TimePrecision.DAY
            },
        )
    }
    var year by remember(base) { mutableStateOf(base.year) }
    var month by remember(base) { mutableStateOf(base.monthValue) }
    var day by remember(base) { mutableStateOf(base.dayOfMonth) }
    var hour by remember(base) { mutableStateOf(base.hour) }
    var minute by remember(base) { mutableStateOf(base.minute) }

    fun monthDays(): Int = YearMonth.of(year, month).lengthOfMonth()

    fun result(): Long {
        val m = if (precision >= TimePrecision.MONTH) month else 1
        val d = if (precision >= TimePrecision.DAY) minOf(day, YearMonth.of(year, m).lengthOfMonth()) else 1
        val h = if (precision >= TimePrecision.MINUTE) hour else 0
        val mi = if (precision >= TimePrecision.MINUTE) minute else 0
        return LocalDateTime.of(year, m, d, h, mi)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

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
                        onClick = onDismiss,
                    ),
            )
        }

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(250)) + scaleIn(tween(250), initialScale = 1.1f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .width(300.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 20.dp, bottom = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = title,
                            style = TextStyle(
                                color = colors.label,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.fill),
                    ) {
                        listOf(
                            TimePrecision.YEAR to "年",
                            TimePrecision.MONTH to "月",
                            TimePrecision.DAY to "日",
                            TimePrecision.MINUTE to "时间",
                        ).forEach { (value, name) ->
                            val on = precision == value
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) colors.accent else Color.Transparent)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { precision = value },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    text = name,
                                    style = TextStyle(
                                        color = if (on) Color.White else colors.label,
                                        fontSize = 15.sp,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                            }
                        }
                    }

                    DateStepper("年", year, { year = (year - 1).coerceAtLeast(1900) }, { year = (year + 1).coerceAtMost(2100) })
                    if (precision >= TimePrecision.MONTH) {
                        DateStepper(
                            "月",
                            month,
                            { month = if (month <= 1) 12 else month - 1 },
                            { month = if (month >= 12) 1 else month + 1 },
                        )
                    }
                    if (precision >= TimePrecision.DAY) {
                        DateStepper(
                            "日",
                            minOf(day, monthDays()),
                            { day = if (minOf(day, monthDays()) <= 1) monthDays() else minOf(day, monthDays()) - 1 },
                            { day = if (minOf(day, monthDays()) >= monthDays()) 1 else minOf(day, monthDays()) + 1 },
                        )
                    }
                    if (precision >= TimePrecision.MINUTE) {
                        DateStepper("时", hour, { hour = if (hour <= 0) 23 else hour - 1 }, { hour = if (hour >= 23) 0 else hour + 1 })
                        DateStepper("分", minute, { minute = if (minute <= 0) 59 else minute - 1 }, { minute = if (minute >= 59) 0 else minute + 1 })
                    }
                    Spacer(Modifier.height(10.dp))

                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                    Row(Modifier.fillMaxWidth().height(44.dp)) {
                        DateButton(cancelText, false, onDismiss, Modifier.weight(1f))
                        Box(Modifier.width(0.5.dp).fillMaxSize().background(colors.separator))
                        DateButton(confirmText, true, { onConfirm(result(), precision) }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DateStepper(label: String, value: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    val colors = IslandTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, style = TextStyle(color = colors.label, fontSize = 17.sp))
        Spacer(Modifier.weight(1f))
        StepButton("−", onMinus)
        Box(Modifier.width(64.dp), contentAlignment = Alignment.Center) {
            BasicText(
                text = value.toString(),
                style = TextStyle(
                    color = colors.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                ),
            )
        }
        StepButton("+", onPlus)
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.fill)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = text, style = TextStyle(color = colors.accent, fontSize = 22.sp))
    }
}

@Composable
private fun DateButton(text: String, bold: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .fillMaxSize()
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                color = colors.accent,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.Center,
            ),
        )
    }
}
