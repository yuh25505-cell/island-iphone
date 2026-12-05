package com.island.phone.data.settings

import com.island.phone.net.ApiFormat
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private const val API_FILE_FORMAT = "island-api"

// API 预设池和各功能设置的导出、导入。导出文件里密钥是明文，要自己保管好
object ApiTransfer {

    suspend fun export(store: ApiStore): String {
        val presets = store.presets.first()
        val kinds = store.kindConfigs.first()
        val presetArray = JSONArray()
        presets.forEach { p ->
            presetArray.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("format", p.format.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", p.apiKey)
                    .put("model", p.model),
            )
        }
        val kindObject = JSONObject()
        kinds.forEach { (kind, c) -> kindObject.put(kind.key, c.toJson()) }
        return JSONObject()
            .put("format", API_FILE_FORMAT)
            .put("version", 2)
            .put("presets", presetArray)
            .put("kinds", kindObject)
            .put("imageGen", store.imageGen.current().toJson())
            .toString(2)
    }

    // 返回导入的预设个数，文件不对返回 -1
    suspend fun import(store: ApiStore, raw: String, overwrite: Boolean): Int {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return -1
        if (root.optString("format") != API_FILE_FORMAT) return -1
        val array = root.optJSONArray("presets") ?: return -1
        val list = runCatching {
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ApiPreset(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    format = runCatching { ApiFormat.valueOf(o.optString("format")) }
                        .getOrDefault(ApiFormat.OPENAI),
                    baseUrl = o.optString("baseUrl"),
                    apiKey = o.optString("apiKey"),
                    model = o.optString("model"),
                )
            }
        }.getOrNull() ?: return -1

        val incoming = LinkedHashMap<ApiKind, ApiKindConfig>()
        val kinds = root.optJSONObject("kinds")
        if (kinds != null) {
            kinds.keys().forEach { key ->
                val kind = ApiKind.fromKey(key) ?: return@forEach
                val item = kinds.optJSONObject(key) ?: return@forEach
                incoming[kind] = kindConfigFromJson(item, kind)
            }
        } else {
            val bindings = root.optJSONObject("bindings")
            bindings?.keys()?.forEach { key ->
                val kind = ApiKind.fromKey(key) ?: return@forEach
                val item = bindings.optJSONObject(key) ?: return@forEach
                val p = list.firstOrNull { it.id == item.optString("presetId") } ?: return@forEach
                incoming[kind] = ApiKindConfig(
                    format = p.format,
                    baseUrl = p.baseUrl,
                    apiKey = p.apiKey,
                    model = p.model,
                    stream = item.optBoolean("stream", kind.chatLike),
                    presetId = p.id,
                )
            }
        }

        if (overwrite) {
            store.presets.first().forEach { store.deletePreset(it.id) }
            ApiKind.values().forEach { store.clearKindConfig(it) }
        }
        list.forEach { store.savePreset(it) }

        val alreadySet = store.kindConfigs.first().keys
        incoming.forEach { (kind, config) ->
            if (kind !in alreadySet) store.saveKindConfig(kind, config)
        }

        // 生图的生成设定：覆盖时整个换掉（文件里没有就清空）；合并时只补上没有的预设
        val imageGen = root.optJSONObject("imageGen")
        if (imageGen != null) {
            store.imageGen.import(imageGen, overwrite)
        } else if (overwrite) {
            store.imageGen.clear()
        }
        return list.size
    }
}
