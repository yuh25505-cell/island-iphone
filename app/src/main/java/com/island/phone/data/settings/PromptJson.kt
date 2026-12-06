package com.island.phone.data.settings

import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.ai.prompt.PromptGroup
import com.island.phone.ai.prompt.PromptModule
import com.island.phone.ai.prompt.PromptPreset
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.ai.prompt.PromptStats
import com.island.phone.ai.prompt.PromptTask
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// 预设和文件之间互相转换，存储和导入导出共用这一份
// 新结构（schema 2）：任务指令也是条目，放在 C 组，每条带 task；旧结构里按 App 存的 tasks 读出来时自动升级成条目
// withHistory：是否带上每条的「撤销」旧版本。本机保存要带，导出给别人不带
internal object PromptJson {

    private const val SCHEMA = 2
    private const val OLD_TASK_HEAD = "=== 任务指令 ==="

    // 任务指令发给模型的默认标题（原来放在已经删掉的旧拼装器里）
    private const val TASK_TITLE = "这一次"

    fun presetToJson(p: PromptPreset, withHistory: Boolean = true): JSONObject {
        val modules = JSONArray()
        p.modules.forEach { m ->
            val o = JSONObject()
                .put("id", m.id)
                .put("slot", m.slot?.key ?: "")
                .put("group", m.group.name)
                .put("title", m.title)
                .put("enabled", m.enabled)
                .put("text", m.text)
            val modelTitle = m.modelTitle
            if (modelTitle != null) o.put("modelTitle", modelTitle)
            val task = m.task
            if (task != null) o.put("task", task)
            if (withHistory && m.history.isNotEmpty()) {
                val history = JSONArray()
                m.history.takeLast(PromptStats.HISTORY_MAX).forEach { history.put(it) }
                o.put("history", history)
            }
            modules.put(o)
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("id", p.id)
            .put("name", p.name)
            .put("modules", modules)
    }

    fun presetFromJson(o: JSONObject): PromptPreset {
        val array = o.optJSONArray("modules") ?: JSONArray()
        val raw = ArrayList<PromptModule>()
        for (i in 0 until array.length()) {
            val m = array.getJSONObject(i)
            val slot = PromptSlot.fromKey(m.optString("slot"))
            val group = PromptGroup.values().firstOrNull { it.name == m.optString("group") }
                ?: slot?.group
                ?: PromptGroup.B
            val historyArray = m.optJSONArray("history")
            val history = if (historyArray == null) {
                emptyList()
            } else {
                (0 until historyArray.length()).map { historyArray.optString(it) }
            }
            raw.add(
                PromptModule(
                    id = m.optString("id").ifBlank { slot?.key ?: UUID.randomUUID().toString() },
                    slot = slot,
                    group = group,
                    title = m.optString("title"),
                    enabled = m.optBoolean("enabled", slot?.defaultEnabled ?: true),
                    text = if (m.has("text")) m.optString("text") else slot?.defaultText.orEmpty(),
                    modelTitle = if (m.has("modelTitle")) m.optString("modelTitle") else null,
                    task = m.optString("task").ifBlank { null },
                    history = history,
                ),
            )
        }
        raw.addAll(upgradeOldTasks(o.optJSONObject("tasks"), raw))
        return PromptPreset(
            id = o.getString("id"),
            name = o.optString("name"),
            modules = PromptDefaults.normalize(raw),
        )
    }

    // 旧预设里每个 App 一整段的任务文字，原样变成 C 组里的一条自己新增的条目，内容一个字不丢。
    // 编号固定成 task_App名，每次读出来都是同一条，保存以后就不再有旧的 tasks 了
    private fun upgradeOldTasks(old: JSONObject?, existing: List<PromptModule>): List<PromptModule> {
        if (old == null) return emptyList()
        val list = ArrayList<PromptModule>()
        old.keys().forEach { key ->
            val id = "task_$key"
            val text = old.optString(key).trim().removePrefix(OLD_TASK_HEAD).trim()
            if (text.isEmpty() || existing.any { it.id == id }) return@forEach
            val label = PromptTask.fromKey(key)?.label ?: key
            list.add(
                PromptModule(
                    id = id,
                    slot = null,
                    group = PromptGroup.C,
                    title = label + "任务指令",
                    enabled = true,
                    text = text,
                    modelTitle = TASK_TITLE,
                    task = key,
                ),
            )
        }
        return list
    }
}
