package com.island.phone.ai.voice

import android.content.Context
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageKind
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.net.SttClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

// 语音转文字（P9-1g）：我发出一条语音后，在后台把录音转成文字写进这条消息。
// 没配置「语音转文字」接口、录音读不出、接口出错，一律什么都不改（这条语音就没有文字），不影响发送。
// 用软件自己的后台范围跑，所以转到一半退出对话页也会转完。发给模型时有文字就带文字（ChatLineWriter 已经这样写）
object VoiceTranscriber {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun run(context: Context, db: IslandDatabase, messageId: Long, path: String, onDone: () -> Unit) {
        val app = context.applicationContext
        scope.launch {
            val text = transcribe(app, path)
            if (text.isBlank()) return@launch
            val dao = db.messageDao()
            val current = dao.byId(messageId) ?: return@launch
            // 转的过程中这条被撤回、被删了，就不写回去
            if (current.kind != MessageKind.VOICE || current.filePath != path) return@launch
            dao.update(current.copy(content = text))
            onDone()
        }
    }

    // 转好返回文字，任何原因没转成返回空字符串
    suspend fun transcribe(context: Context, path: String): String {
        val file = File(path)
        if (!file.isFile || file.length() == 0L) return ""
        return try {
            val config = ApiStore(context.applicationContext).configFor(ApiKind.STT)
                ?.takeIf { it.baseUrl.isNotBlank() && it.model.isNotBlank() }
                ?: return ""
            SttClient().transcribe(config, file).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }
    }
}
