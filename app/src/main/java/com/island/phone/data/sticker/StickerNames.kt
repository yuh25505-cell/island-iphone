package com.island.phone.data.sticker

import android.graphics.BitmapFactory

// 表情包名字、画面内容的清理规则，以及图片格式判断
object StickerNames {
    const val MAX_NAME = 40
    private const val MAX_DESCRIPTION = 80
    private const val MAX_GROUP = 24

    // 固定的默认分组（分组号 0，不存进分组表）。别的分组不能叫这个名字
    private const val DEFAULT_GROUP = "默认分组"

    // 名字里不允许出现：全角竖线、英文双引号、换行（模型清单用它们分隔）
    private fun bad(c: Char): Boolean = c == '｜' || c == '"' || c == '\n' || c == '\r'

    // 输入框里一边打字一边拦
    fun filterTyping(raw: String): String = raw.filterNot { bad(it) }.take(MAX_NAME)

    fun clean(raw: String): String = raw.filterNot { bad(it) }.trim().take(MAX_NAME)

    fun cleanDescription(raw: String): String = raw.filterNot { bad(it) }.trim().take(MAX_DESCRIPTION)

    // 返回空表示不能用作分组名（建分组时会落到默认分组，改名时不改）
    fun cleanGroup(raw: String): String {
        val name = raw.filterNot { bad(it) }.trim().trimEnd('：', ':', '；', ';', ' ').trim().take(MAX_GROUP)
        return if (name == DEFAULT_GROUP) "" else name
    }

    // 导入文件里的名字是软件自动生成的（一串数字、mmexport、IMG 这类）
    private val AUTO = Regex("^\\D{0,12}[_\\- ]?\\d{4,}\\D{0,6}$")

    fun looksAuto(name: String): Boolean = name.isBlank() || AUTO.matches(name.trim())
}

object StickerBytes {
    // 图片能不能解开，能就返回合适的扩展名；原样保存字节，动图不会被破坏
    fun extension(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return when {
            b0 == 0x47 && b1 == 0x49 && b2 == 0x46 -> "gif"
            b0 == 0x89 && b1 == 0x50 -> "png"
            b0 == 0xFF && b1 == 0xD8 -> "jpg"
            bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() -> "webp"
            else -> when (bounds.outMimeType) {
                "image/webp" -> "webp"
                "image/png" -> "png"
                "image/jpeg" -> "jpg"
                "image/gif" -> "gif"
                "image/heif", "image/heic" -> "heic"
                else -> "img"
            }
        }
    }
}
