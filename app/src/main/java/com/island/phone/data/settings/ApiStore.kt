package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.island.phone.net.ApiConfig
import com.island.phone.net.ApiFormat
import com.island.phone.net.FormatTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class ApiKind(val key: String, val label: String, val chatLike: Boolean) {
    CHAT("chat", "聊天", true),
    MEMORY("memory", "记忆总结", true),
    VECTOR("vector", "向量记忆", false),
    RERANK("rerank", "重排", false),
    VISION("vision", "识图", true),
    MINIMAX("minimax", "MiniMax 语音", false),
    FISH("fish", "Fish Audio 语音", false),
    STT("stt", "语音转文字", false),
    IMAGE("image", "生图", false),
    ;

    companion object {
        fun fromKey(key: String?): ApiKind? = values().firstOrNull { it.key == key }
    }
}

// 重排没填「单次条数」时用的默认值。向量记忆从 0.1.233 起不再用默认数字：没填就一条一条送
// （VECTOR_DEFAULT_BATCH 留着不删，只是不再用于向量记忆的默认值）
const val VECTOR_DEFAULT_BATCH = 16
const val RERANK_DEFAULT_CANDIDATES = 50

data class ApiPreset(
    val id: String,
    val name: String,
    val format: ApiFormat,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
)

data class ApiBinding(val presetId: String, val stream: Boolean)

// 每个功能自己的接口设置。presetId 表示它是从哪个预设方案来的，可以空
// groupId 只有 MiniMax 语音用得上（GID）
// formatTier 是用户选的「格式保障」（默认自动）；probedTier 是「测试连接」时探测到的档位，换了接口、密钥或模型就作废
// 向量记忆用 dimensions、batchSize、maxChars；重排用 topN、batchSize、maxChars、minScore。0 或空表示默认、不限制
data class ApiKindConfig(
    val format: ApiFormat = ApiFormat.OPENAI,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val stream: Boolean = true,
    val temperature: Double? = null,
    val presetId: String? = null,
    val groupId: String = "",
    val formatTier: FormatTier = FormatTier.AUTO,
    val probedTier: FormatTier? = null,
    val dimensions: Int = 0,
    val batchSize: Int = 0,
    val maxChars: Int = 0,
    val topN: Int = 0,
    val minScore: Double? = null,
)

fun ApiKindConfig.toJson(): JSONObject {
    val o = JSONObject()
        .put("format", format.name)
        .put("baseUrl", baseUrl)
        .put("apiKey", apiKey)
        .put("model", model)
        .put("stream", stream)
    temperature?.let { o.put("temperature", it) }
    presetId?.let { o.put("presetId", it) }
    if (groupId.isNotBlank()) o.put("groupId", groupId)
    if (formatTier != FormatTier.AUTO) o.put("formatTier", formatTier.key)
    probedTier?.let { o.put("probedTier", it.key) }
    if (dimensions > 0) o.put("dimensions", dimensions)
    if (batchSize > 0) o.put("batchSize", batchSize)
    if (maxChars > 0) o.put("maxChars", maxChars)
    if (topN > 0) o.put("topN", topN)
    minScore?.let { o.put("minScore", it) }
    return o
}

fun kindConfigFromJson(o: JSONObject, kind: ApiKind): ApiKindConfig = ApiKindConfig(
    format = runCatching { ApiFormat.valueOf(o.optString("format")) }.getOrDefault(ApiFormat.OPENAI),
    baseUrl = o.optString("baseUrl"),
    apiKey = o.optString("apiKey"),
    model = o.optString("model"),
    stream = o.optBoolean("stream", kind.chatLike),
    temperature = if (o.has("temperature") && !o.isNull("temperature")) o.optDouble("temperature") else null,
    presetId = o.optString("presetId").ifBlank { null },
    groupId = o.optString("groupId"),
    formatTier = FormatTier.fromKey(o.optString("formatTier").ifBlank { null }),
    probedTier = o.optString("probedTier").ifBlank { null }
        ?.let { FormatTier.fromKey(it) }
        ?.takeIf { it != FormatTier.AUTO },
    dimensions = o.optInt("dimensions", 0).coerceAtLeast(0),
    batchSize = o.optInt("batchSize", 0).coerceAtLeast(0),
    maxChars = o.optInt("maxChars", 0).coerceAtLeast(0),
    topN = o.optInt("topN", 0).coerceAtLeast(0),
    minScore = if (o.has("minScore") && !o.isNull("minScore")) o.optDouble("minScore") else null,
)

// 预设池 + 每个功能各自的接口设置。和其他设置存在同一个文件里，跟着备份走
class ApiStore(private val context: Context) {
    private val presetsKey = stringPreferencesKey("api_presets")
    private val bindingsKey = stringPreferencesKey("api_bindings")
    private val kindConfigsKey = stringPreferencesKey("api_kind_configs")

    // 生图的「生成设定」（尺寸、质量、提示词、提示词预设），跟着 API 的导出导入一起走
    val imageGen = ImageGenStore(context)

    val presets: Flow<List<ApiPreset>> = context.settingsDataStore.data.map { decodePresets(it[presetsKey]) }

    val bindings: Flow<Map<ApiKind, ApiBinding>> =
        context.settingsDataStore.data.map { decodeBindings(it[bindingsKey]) }

    // 每个功能现在生效的设置。老版本只选了预设的，也会自动算出来
    val kindConfigs: Flow<Map<ApiKind, ApiKindConfig>> =
        context.settingsDataStore.data.map { effective(it) }

    suspend fun savePreset(preset: ApiPreset) {
        context.settingsDataStore.edit { prefs ->
            val list = decodePresets(prefs[presetsKey]).toMutableList()
            val index = list.indexOfFirst { it.id == preset.id }
            if (index >= 0) list[index] = preset else list.add(preset)
            prefs[presetsKey] = encodePresets(list)
        }
    }

    suspend fun deletePreset(id: String) {
        context.settingsDataStore.edit { prefs ->
            val list = decodePresets(prefs[presetsKey]).filter { it.id != id }
            prefs[presetsKey] = encodePresets(list)
            val kept = decodeBindings(prefs[bindingsKey]).filterValues { it.presetId != id }
            prefs[bindingsKey] = encodeBindings(kept)
            val configs = decodeKindConfigs(prefs[kindConfigsKey]).mapValues { (_, c) ->
                if (c.presetId == id) c.copy(presetId = null) else c
            }
            prefs[kindConfigsKey] = encodeKindConfigs(configs)
        }
    }

    suspend fun saveKindConfig(kind: ApiKind, config: ApiKindConfig) {
        context.settingsDataStore.edit { prefs ->
            val previous = effective(prefs)[kind]
            val map = decodeKindConfigs(prefs[kindConfigsKey]).toMutableMap()
            // 换了接口、密钥或模型，之前探测到的格式保障档位作废
            map[kind] = config.forSaving(previous)
            prefs[kindConfigsKey] = encodeKindConfigs(map)
        }
    }

    // 「测试连接」探测到的档位。只在这个功能的接口、密钥、模型都没变时才记下，测试途中改了设置就不记
    suspend fun saveProbedTier(kind: ApiKind, tier: FormatTier, basedOn: ApiKindConfig) {
        context.settingsDataStore.edit { prefs ->
            val current = effective(prefs)[kind] ?: return@edit
            if (!current.sameConnection(basedOn)) return@edit
            val map = decodeKindConfigs(prefs[kindConfigsKey]).toMutableMap()
            map[kind] = current.copy(probedTier = tier.takeIf { it != FormatTier.AUTO })
            prefs[kindConfigsKey] = encodeKindConfigs(map)
        }
    }

    suspend fun clearKindConfig(kind: ApiKind) {
        context.settingsDataStore.edit { prefs ->
            val map = decodeKindConfigs(prefs[kindConfigsKey]).toMutableMap()
            map.remove(kind)
            prefs[kindConfigsKey] = encodeKindConfigs(map)
            val b = decodeBindings(prefs[bindingsKey]).toMutableMap()
            b.remove(kind)
            prefs[bindingsKey] = encodeBindings(b)
        }
    }

    suspend fun bind(kind: ApiKind, presetId: String) {
        context.settingsDataStore.edit { prefs ->
            val map = decodeBindings(prefs[bindingsKey]).toMutableMap()
            val stream = map[kind]?.stream ?: kind.chatLike
            map[kind] = ApiBinding(presetId, stream)
            prefs[bindingsKey] = encodeBindings(map)
        }
    }

    suspend fun unbind(kind: ApiKind) {
        context.settingsDataStore.edit { prefs ->
            val map = decodeBindings(prefs[bindingsKey]).toMutableMap()
            map.remove(kind)
            prefs[bindingsKey] = encodeBindings(map)
        }
    }

    suspend fun setStream(kind: ApiKind, stream: Boolean) {
        context.settingsDataStore.edit { prefs ->
            val map = decodeBindings(prefs[bindingsKey]).toMutableMap()
            val old = map[kind] ?: return@edit
            map[kind] = old.copy(stream = stream)
            prefs[bindingsKey] = encodeBindings(map)
        }
    }

    // 其他功能要调用接口时，从这里拿到可直接使用的配置（格式保障档位已经算成具体的一档）
    suspend fun configFor(kind: ApiKind): ApiConfig? {
        val cfg = effective(context.settingsDataStore.data.first())[kind] ?: return null
        // 向量记忆没填「单次条数」就是 0，向量化时一条一条送；重排还是用原来的默认值
        val defaultBatch = when (kind) {
            ApiKind.RERANK -> RERANK_DEFAULT_CANDIDATES
            else -> 0
        }
        return ApiConfig(
            format = cfg.format,
            baseUrl = cfg.baseUrl.trim(),
            apiKey = cfg.apiKey.trim(),
            model = cfg.model.trim(),
            stream = cfg.stream,
            temperature = cfg.temperature,
            groupId = cfg.groupId.trim(),
            formatTier = if (kind.chatLike) cfg.resolvedTier() else FormatTier.PLAIN,
            dimensions = cfg.dimensions,
            batchSize = if (cfg.batchSize > 0) cfg.batchSize else defaultBatch,
            maxChars = cfg.maxChars,
            topN = cfg.topN,
            minScore = cfg.minScore,
        )
    }

    private fun effective(prefs: Preferences): Map<ApiKind, ApiKindConfig> {
        val map = LinkedHashMap(decodeKindConfigs(prefs[kindConfigsKey]))
        val presets = decodePresets(prefs[presetsKey])
        decodeBindings(prefs[bindingsKey]).forEach { (kind, b) ->
            if (kind in map) return@forEach
            val p = presets.firstOrNull { it.id == b.presetId } ?: return@forEach
            map[kind] = ApiKindConfig(p.format, p.baseUrl, p.apiKey, p.model, b.stream, null, p.id)
        }
        return map
    }

    private fun decodeKindConfigs(raw: String?): Map<ApiKind, ApiKindConfig> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<ApiKind, ApiKindConfig>()
            obj.keys().forEach { key ->
                val kind = ApiKind.fromKey(key) ?: return@forEach
                map[kind] = kindConfigFromJson(obj.getJSONObject(key), kind)
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeKindConfigs(map: Map<ApiKind, ApiKindConfig>): String {
        val obj = JSONObject()
        map.forEach { (kind, c) -> obj.put(kind.key, c.toJson()) }
        return obj.toString()
    }

    private fun decodePresets(raw: String?): List<ApiPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ApiPreset(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    format = runCatching { ApiFormat.valueOf(o.optString("format")) }.getOrDefault(ApiFormat.OPENAI),
                    baseUrl = o.optString("baseUrl"),
                    apiKey = o.optString("apiKey"),
                    model = o.optString("model"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodePresets(list: List<ApiPreset>): String {
        val array = JSONArray()
        list.forEach { p ->
            array.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("format", p.format.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", p.apiKey)
                    .put("model", p.model),
            )
        }
        return array.toString()
    }

    private fun decodeBindings(raw: String?): Map<ApiKind, ApiBinding> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<ApiKind, ApiBinding>()
            obj.keys().forEach { key ->
                val kind = ApiKind.fromKey(key) ?: return@forEach
                val item = obj.getJSONObject(key)
                map[kind] = ApiBinding(item.getString("presetId"), item.optBoolean("stream", kind.chatLike))
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeBindings(map: Map<ApiKind, ApiBinding>): String {
        val obj = JSONObject()
        map.forEach { (kind, binding) ->
            obj.put(kind.key, JSONObject().put("presetId", binding.presetId).put("stream", binding.stream))
        }
        return obj.toString()
    }
}
