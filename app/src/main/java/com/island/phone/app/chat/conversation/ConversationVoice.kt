package com.island.phone.app.chat.conversation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.glass.liquidGlass
import kotlinx.coroutines.delay
import java.io.File

// 语音消息（P9-1g）：语音气泡、播放（同一时间只放一条）、按住录音。
// 存法：消息类型 VOICE，content 放文字（角色说的话，或以后转出来的字，可以为空），filePath 放录音文件；秒数从录音文件里读，没有文件就按字数估

private const val MAX_VOICE_MS = 60_000L

fun voiceSeconds(path: String?, text: String): Int {
    if (path != null) {
        val retriever = MediaMetadataRetriever()
        val ms = try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
        if (ms != null) return ((ms + 500) / 1000).toInt().coerceAtLeast(1)
    }
    return (text.length / 4).coerceIn(1, 60)
}

object VoicePlayer {
    var playingPath by mutableStateOf<String?>(null)
        private set
    private var player: MediaPlayer? = null

    fun toggle(path: String) {
        val same = playingPath == path
        stop()
        if (same) return
        val next = MediaPlayer()
        try {
            next.setDataSource(path)
            next.setOnCompletionListener { stop() }
            next.prepare()
            next.start()
            player = next
            playingPath = path
        } catch (e: Exception) {
            next.release()
        }
    }

    fun stop() {
        player?.release()
        player = null
        playingPath = null
    }
}

// 语音气泡：点一下播放（没有录音文件的直接展开文字），下面的小箭头展开或收起文字
@Composable
fun ChatVoiceBubble(path: String?, text: String, mine: Boolean, flash: Boolean, onLongPress: () -> Unit) {
    val colors = IslandTheme.colors
    val seconds = remember(path, text) { voiceSeconds(path, text) }
    var expanded by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(0) }
    val playing = path != null && VoicePlayer.playingPath == path
    val latestLongPress by rememberUpdatedState(onLongPress)
    val latestPath by rememberUpdatedState(path)
    val fill = if (mine) colors.accent else colors.gray5
    val ink = if (mine) Color.White else colors.label

    LaunchedEffect(playing) {
        phase = 0
        while (playing) {
            delay(120)
            phase++
        }
    }

    Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Row(
            Modifier
                .clip(RoundedCornerShape(19.dp))
                .background(if (flash) fill.copy(alpha = 0.5f) else fill)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            val file = latestPath
                            if (file != null) VoicePlayer.toggle(file) else expanded = !expanded
                        },
                        onLongPress = { latestLongPress() },
                    )
                }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(14.dp)) {
                if (playing) {
                    val w = size.width * 0.22f
                    drawLine(ink, Offset(w, w), Offset(w, size.height - w), w, StrokeCap.Round)
                    drawLine(ink, Offset(size.width - w, w), Offset(size.width - w, size.height - w), w, StrokeCap.Round)
                } else {
                    val triangle = Path().apply {
                        moveTo(size.width * 0.12f, 0f)
                        lineTo(size.width, size.height / 2f)
                        lineTo(size.width * 0.12f, size.height)
                        close()
                    }
                    drawPath(triangle, ink)
                }
            }
            Spacer(Modifier.width(10.dp))
            val bars = (8 + seconds / 2).coerceAtMost(26)
            Canvas(Modifier.width((bars * 5).dp).height(20.dp)) {
                val step = size.width / bars
                for (i in 0 until bars) {
                    val level = 0.25f + 0.75f * ((i * 7 + phase * 3) % 11) / 10f
                    val half = size.height * level / 2f
                    val x = step * i + step / 2f
                    drawLine(ink, Offset(x, size.height / 2f - half), Offset(x, size.height / 2f + half), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(10.dp))
            BasicText("${seconds}″", style = TextStyle(color = ink, fontSize = 15.sp))
        }
        if (text.isNotBlank()) {
            Box(
                Modifier
                    .size(width = 40.dp, height = 22.dp)
                    .pointerInput(Unit) { detectTapGestures(onTap = { expanded = !expanded }) },
                contentAlignment = Alignment.Center,
            ) {
                val tint = colors.secondaryLabel
                val up = expanded
                Canvas(Modifier.size(width = 14.dp, height = 7.dp)) {
                    val tip = if (up) 0f else size.height
                    val base = size.height - tip
                    drawLine(tint, Offset(0f, base), Offset(size.width / 2f, tip), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(tint, Offset(size.width / 2f, tip), Offset(size.width, base), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        if (expanded && text.isNotBlank()) {
            BasicText(
                text = text,
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.gray5)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                style = TextStyle(color = colors.label, fontSize = 16.sp),
            )
        }
    }
}

private class VoiceRecording {
    var active by mutableStateOf(false)
    var cancelling by mutableStateOf(false)
    var elapsedMs by mutableStateOf(0L)
    val levels = mutableStateListOf<Float>()
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    fun start(context: Context, folder: File) {
        if (recorder != null) return
        VoicePlayer.stop()
        folder.mkdirs()
        val target = File(folder, "voice_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioSamplingRate(44100)
            next.setAudioEncodingBitRate(64000)
            next.setOutputFile(target.absolutePath)
            next.prepare()
            next.start()
        } catch (e: Exception) {
            next.release()
            target.delete()
            return
        }
        recorder = next
        file = target
        startedAt = System.currentTimeMillis()
        elapsedMs = 0L
        cancelling = false
        levels.clear()
        active = true
    }

    fun tick() {
        val current = recorder ?: return
        elapsedMs = System.currentTimeMillis() - startedAt
        val amplitude = runCatching { current.maxAmplitude }.getOrDefault(0)
        levels.add((amplitude / 12000f).coerceIn(0.08f, 1f))
        if (levels.size > 24) levels.removeAt(0)
    }

    // 结束录音；send 为真且录够半秒返回文件路径，否则删掉文件返回空
    fun finish(send: Boolean): String? {
        val current = recorder ?: return null
        val target = file
        recorder = null
        file = null
        active = false
        val long = System.currentTimeMillis() - startedAt >= 500L
        val stopped = runCatching { current.stop() }.isSuccess
        current.release()
        if (send && long && stopped) return target?.absolutePath
        target?.delete()
        return null
    }
}

// 麦克风按钮：按住录音，上滑松手取消，直接松手发送，最长 60 秒。folder 是录音存放的文件夹
@Composable
fun VoiceMicButton(folder: File, onRecorded: (path: String) -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val recording = remember { VoiceRecording() }
    val latestRecorded by rememberUpdatedState(onRecorded)
    val latestFolder by rememberUpdatedState(folder)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    DisposableEffect(Unit) {
        onDispose {
            recording.finish(false)
            VoicePlayer.stop()
        }
    }
    LaunchedEffect(recording.active) {
        while (recording.active) {
            delay(100)
            recording.tick()
            if (recording.elapsedMs >= MAX_VOICE_MS) {
                recording.finish(!recording.cancelling)?.let { latestRecorded(it) }
            }
        }
    }

    Box(
        Modifier
            .size(40.dp)
            .liquidGlass(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (!allowed) {
                        permission.launch(Manifest.permission.RECORD_AUDIO)
                        return@awaitEachGesture
                    }
                    recording.start(context, latestFolder)
                    var released = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            recording.cancelling = change.position.y < -80.dp.toPx()
                            change.consume()
                            if (!change.pressed) {
                                released = true
                                break
                            }
                        }
                    } finally {
                        recording.finish(released && !recording.cancelling)?.let { latestRecorded(it) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (recording.active) colors.accent else colors.label
        Canvas(Modifier.size(20.dp)) {
            val line = 2.dp.toPx()
            val c = size.width / 2f
            drawLine(tint, Offset(c, size.height * 0.18f), Offset(c, size.height * 0.48f), size.width * 0.34f, StrokeCap.Round)
            drawArc(
                tint,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.64f, size.height * 0.6f),
                style = Stroke(width = line, cap = StrokeCap.Round),
            )
            drawLine(tint, Offset(c, size.height * 0.78f), Offset(c, size.height - line / 2f), line, StrokeCap.Round)
        }
    }

    if (recording.active) {
        val red = Color(0xFFFF3B30)
        Popup(alignment = Alignment.Center) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (recording.cancelling) red else colors.gray5)
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val ink = if (recording.cancelling) Color.White else colors.label
                Canvas(Modifier.width(144.dp).height(44.dp)) {
                    val step = size.width / 24f
                    recording.levels.forEachIndexed { i, level ->
                        val half = size.height * level / 2f
                        val x = step * i + step / 2f
                        drawLine(ink, Offset(x, size.height / 2f - half), Offset(x, size.height / 2f + half), 3.dp.toPx(), StrokeCap.Round)
                    }
                }
                Spacer(Modifier.height(8.dp))
                BasicText("${recording.elapsedMs / 1000}″", style = TextStyle(color = ink, fontSize = 17.sp))
            }
        }
    }
}
