package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// 生图的「生成设定」：尺寸、质量、正面提示词、负面提示词，加上可以切换的提示词预设
// 空字符串表示「默认」，请求时不传这一项
data class ImageGenPreset(
    val id: String,
    val name: String,
    val positive: String,
    val negative: String,
)

data class ImageGenSettings(
    val size: String = "",
    val quality: String = "",
    val positive: String = "",
    val negative: String = "",
    val activePresetId: String? = null,
    val presets: List<ImageGenPreset> = emptyList(),
) {
    val activePreset: ImageGenPreset?
        get() = presets.firstOrNull { it.id == activePresetId }

    val isBlank: Boolean
        get() = size.isEmpty() && quality.isEmpty() && positive.isEmpty() && negative.isEmpty() && presets.isEmpty()

    // 正在用某个预设时，改提示词会同时改到这个预设里
    fun withPositive(text: String): ImageGenSettings = copy(
        positive = text,
        presets = presets.map { if (it.id == activePresetId) it.copy(positive = text) else it },
    )

    fun withNegative(text: String): ImageGenSettings = copy(
        negative = text,
        presets = presets.map { if (it.id == activePresetId) it.copy(negative = text) else it },
    )

    fun usePreset(id: String): ImageGenSettings {
        val p = presets.firstOrNull { it.id == id } ?: return this
        return copy(positive = p.positive, negative = p.negative, activePresetId = id)
    }

    fun addPreset(name: String): ImageGenSettings {
        val p = ImageGenPreset(UUID.randomUUID().toString(), name, positive, negative)
        return copy(presets = presets + p, activePresetId = p.id)
    }

    fun renameActive(name: String): ImageGenSettings = copy(
        presets = presets.map { if (it.id == activePresetId) it.copy(name = name) else it },
    )

    fun deleteActive(): ImageGenSettings = copy(
        presets = presets.filter { it.id != activePresetId },
        activePresetId = null,
    )

    fun clearActive(): ImageGenSettings = copy(activePresetId = null)
}

object ImageGenOptions {
    val sizes: List<Pair<String, String>> = listOf(
        "" to "默认",
        "1024x1024" to "1024×1024 方形",
        "1536x1024" to "1536×1024 横版",
        "1024x1536" to "1024×1536 竖版",
        "1792x1024" to "1792×1024 横版",
        "1024x1792" to "1024×1792 竖版",
        "512x512" to "512×512 小图",
    )

    val qualities: List<Pair<String, String>> = listOf(
        "" to "默认",
        "low" to "低",
        "medium" to "中",
        "high" to "高",
    )

    fun sizeLabel(value: String): String = sizes.firstOrNull { it.first == value }?.second ?: value

    fun qualityLabel(value: String): String = qualities.firstOrNull { it.first == value }?.second ?: value
}

fun ImageGenSettings.toJson(): JSONObject {
    val array = JSONArray()
    presets.forEach { p ->
        array.put(
            JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("positive", p.positive)
                .put("negative", p.negative),
        )
    }
    val o = JSONObject()
        .put("size", size)
        .put("quality", quality)
        .put("positive", positive)
        .put("negative", negative)
        .put("presets", array)
    activePresetId?.let { o.put("activePresetId", it) }
    return o
}

fun imageGenFromJson(o: JSONObject): ImageGenSettings {
    val array = o.optJSONArray("presets")
    val presets = if (array == null) {
        emptyList()
    } else {
        (0 until array.length()).mapNotNull { i ->
            val p = array.optJSONObject(i) ?: return@mapNotNull null
            val id = p.optString("id")
            if (id.isBlank()) {
                null
            } else {
                ImageGenPreset(id, p.optString("name"), p.optString("positive"), p.optString("negative"))
            }
        }
    }
    val active = o.optString("activePresetId").ifBlank { null }
        ?.takeIf { id -> presets.any { it.id == id } }
    return ImageGenSettings(
        size = o.optString("size"),
        quality = o.optString("quality"),
        positive = o.optString("positive"),
        negative = o.optString("negative"),
        activePresetId = active,
        presets = presets,
    )
}

// 和其他设置存在同一个文件里，跟着「备份与迁移」的导出、导入走
class ImageGenStore(private val context: Context) {
    private val key = stringPreferencesKey("image_gen_settings")

    val settings: Flow<ImageGenSettings> = context.settingsDataStore.data.map { decode(it[key]) }

    suspend fun current(): ImageGenSettings = settings.first()

    suspend fun update(change: (ImageGenSettings) -> ImageGenSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[key] = change(decode(prefs[key])).toJson().toString()
        }
    }

    suspend fun clear() {
        context.settingsDataStore.edit { prefs -> prefs.remove(key) }
    }

    // 覆盖：整个换成导入的；合并：只补上没有的预设，现有的设定不动（现在还是空的就直接用导入的）
    suspend fun import(o: JSONObject, overwrite: Boolean) {
        val incoming = imageGenFromJson(o)
        update { now ->
            if (overwrite || now.isBlank) {
                incoming
            } else {
                val known = now.presets.map { it.id }.toSet()
                now.copy(presets = now.presets + incoming.presets.filter { it.id !in known })
            }
        }
    }

    private fun decode(raw: String?): ImageGenSettings {
        if (raw.isNullOrBlank()) return ImageGenSettings()
        return runCatching { imageGenFromJson(JSONObject(raw)) }.getOrDefault(ImageGenSettings())
    }
}
