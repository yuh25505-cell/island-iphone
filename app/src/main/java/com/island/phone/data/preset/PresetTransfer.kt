package com.island.phone.data.preset

import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSeed
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray
import org.json.JSONObject

// 导出时的一套预设：预设本身加它的全部条目
data class PresetExportEntry(
    val profile: PresetProfileEntity,
    val items: List<PresetItemEntity>,
)

// 预设文件的导出和导入。只做文字和结构之间的转换，不碰数据库和界面。
// 文件格式：format 是 island-preset，一个文件里可以放多套预设，每套写明场景、名字和全部条目；条目按文件里的先后顺序排，导入时重新编号。
// P4-8 起只认这一种格式，旧版预设文件（format 是 island-prompt）不再支持。
// 导入出来的预设一律不是官方、不在使用中；导出不带历史正文
object PresetTransfer {

    const val FORMAT = "island-preset"
    const val VERSION = 1
    const val DEFAULT_NAME = "导入的预设"

    fun export(entries: List<PresetExportEntry>): String {
        val presets = JSONArray()
        entries.forEach { entry ->
            val items = JSONArray()
            entry.items.sortedWith(compareBy({ it.sortOrder }, { it.id })).forEach { items.put(itemToJson(it)) }
            presets.put(
                JSONObject()
                    .put("scene", entry.profile.scene)
                    .put("name", entry.profile.name)
                    .put("items", items),
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("presets", presets)
            .toString(2)
    }

    // 文件不对、里面一套预设都没有，都返回 null，调用方什么都不写
    fun parse(raw: String, now: Long): List<PresetSeed>? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (root.optString("format") != FORMAT) return null
        val seeds = runCatching { parseNew(root, now) }.getOrNull()
        return seeds?.takeIf { it.isNotEmpty() }
    }

    private fun itemToJson(item: PresetItemEntity): JSONObject {
        val tasks = runCatching { JSONArray(item.taskLimit) }.getOrDefault(JSONArray())
        return JSONObject()
            .put("code", item.stableCode)
            .put("name", item.displayName)
            .put("title", item.promptTitle)
            .put("source", item.contentSource)
            .put("tag", item.itemTag)
            .put("tasks", tasks)
            .put("body", item.body)
            .put("defaultBody", item.defaultBody)
            .put("enabled", item.enabled)
            .put("deletable", item.deletable)
    }

    private fun parseNew(root: JSONObject, now: Long): List<PresetSeed>? {
        val array = root.optJSONArray("presets") ?: return null
        val result = ArrayList<PresetSeed>()
        for (p in 0 until array.length()) {
            val o = array.getJSONObject(p)
            val scene = o.optString("scene").trim()
            if (scene.isEmpty()) return null
            val name = o.optString("name").trim().ifEmpty { DEFAULT_NAME }
            val itemArray = o.optJSONArray("items") ?: JSONArray()
            val codes = HashSet<String>()
            val items = ArrayList<PresetItemSeed>()
            for (i in 0 until itemArray.length()) {
                val m = itemArray.getJSONObject(i)
                var code = m.optString("code").trim().ifEmpty { "custom_import_$i" }
                while (!codes.add(code)) code = code + "_" + i
                val source = m.optInt("source", PresetItemSource.FIXED_TEXT).takeIf { it in 0..4 }
                    ?: PresetItemSource.FIXED_TEXT
                val tag = m.optInt("tag", PresetItemTag.CUSTOM).takeIf { it in 0..4 } ?: PresetItemTag.CUSTOM
                val tasks = JSONArray()
                val taskArray = m.optJSONArray("tasks")
                if (taskArray != null) {
                    for (t in 0 until taskArray.length()) {
                        val task = taskArray.optString(t).trim()
                        if (task.isNotEmpty()) tasks.put(task)
                    }
                }
                items.add(
                    PresetItemSeed(
                        PresetItemEntity(
                            presetId = 0,
                            stableCode = code,
                            displayName = m.optString("name").ifBlank { code },
                            promptTitle = m.optString("title"),
                            contentSource = source,
                            body = m.optString("body"),
                            defaultBody = m.optString("defaultBody"),
                            enabled = m.optBoolean("enabled", true),
                            sortOrder = (i + 1).toLong() * PresetLimits.SORT_GAP,
                            itemTag = tag,
                            taskLimit = tasks.toString(),
                            version = 1,
                            deletable = m.optBoolean("deletable", code.startsWith("custom_")),
                        ),
                    ),
                )
            }
            result.add(
                PresetSeed(
                    PresetProfileEntity(
                        scene = scene,
                        name = name,
                        official = false,
                        inUse = false,
                        version = 1,
                        createdAt = now,
                        updatedAt = now,
                    ),
                    items,
                ),
            )
        }
        return result
    }
}
