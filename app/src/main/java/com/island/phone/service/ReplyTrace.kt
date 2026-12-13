package com.island.phone.service

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 回复记录：把一次回复每一步的时间记下来（发请求、收到回复、每条消息落库、通知有没有发、软件切前后台、
// 被系统冻住的空档），出问题时复制出来对着看。只存在软件自己的文件夹里，只留最近一小段
object ReplyTrace {
    private const val FILE_NAME = "reply_trace.txt"
    private const val MAX_BYTES = 48 * 1024L
    private const val KEEP_LINES = 200

    private val lock = Any()
    private val clock = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun log(context: Context, text: String) {
        runCatching {
            synchronized(lock) {
                val file = fileOf(context)
                if (file.length() > MAX_BYTES) {
                    val tail = file.readLines().takeLast(KEEP_LINES)
                    file.writeText(tail.joinToString("\n", postfix = "\n"))
                }
                file.appendText(clock.format(Date()) + " " + text + "\n")
            }
        }
    }

    fun dump(context: Context): String = runCatching {
        synchronized(lock) {
            val file = fileOf(context)
            if (file.exists()) file.readLines().takeLast(KEEP_LINES).joinToString("\n") else ""
        }
    }.getOrDefault("")

    fun clear(context: Context) {
        runCatching { synchronized(lock) { fileOf(context).delete() } }
    }

    private fun fileOf(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)
}
