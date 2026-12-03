package com.island.phone.ai.parse

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// 解析样本库的自动检查：把 app/src/test/resources/parse_samples 里的真实回复全部过一遍解析。
// 样本：<任务>/<模型家>_<序号>.txt（原始回复），旁边同名的 .expect 是期望结果。
// 任务文件夹里还没有真实样本时，放一个「待采集.pending」占位。
// .expect 没写时，检查会报错并把实际解析结果打出来，确认对了就复制成 .expect。
// .expect 里可以先写几行设置：角色=、用户=、群成员=（逗号隔开）、人物=（逗号隔开）、
// 历史=名字:原话、表情包=名字|画面，其余的行都是期望的解析结果。
class ParseSampleLibraryTest {

    private sealed class Kind {
        class Chat(val scene: ChatScene) : Kind()
        class Memory(val summary: MemorySummaryKind) : Kind()
        class Markup(val spec: MarkupSpec) : Kind()
        object Json : Kind()
        object Plain : Kind()
    }

    private val tasks: Map<String, Kind> = linkedMapOf(
        "chat_private" to Kind.Chat(ChatScene.PRIVATE),
        "chat_group" to Kind.Chat(ChatScene.GROUP),
        "chat_proactive" to Kind.Chat(ChatScene.PROACTIVE),
        "meet" to Kind.Plain,
        "meet_memory" to Kind.Memory(MemorySummaryKind.MEET),
        "dream_game" to Kind.Markup(MarkupSpecs.DREAM),
        "dream_memory" to Kind.Memory(MemorySummaryKind.DREAM),
        "dream_if" to Kind.Markup(MarkupSpecs.IF_LINE),
        "dream_theater" to Kind.Markup(MarkupSpecs.THEATER),
        "chat_memory" to Kind.Memory(MemorySummaryKind.CHAT),
        "drive_wake" to Kind.Json,
        "drive_thoughts" to Kind.Json,
        "calendar_day" to Kind.Json,
        "growth_record" to Kind.Json,
        "moments_post" to Kind.Json,
        "moments_react" to Kind.Json,
        "forum_post" to Kind.Json,
        "forum_comments" to Kind.Json,
        "novel" to Kind.Markup(MarkupSpecs.NOVEL),
        "couple_note" to Kind.Json,
        "couple_love" to Kind.Json,
        "couple_diary" to Kind.Json,
        "couple_question" to Kind.Json,
        "couple_weather" to Kind.Json,
        "meituan_order" to Kind.Json,
        "spy_threads" to Kind.Json,
        "spy_caught" to Kind.Chat(ChatScene.SPY_CAUGHT),
        "album" to Kind.Json,
        "music_together" to Kind.Chat(ChatScene.MUSIC_TOGETHER),
        "vision" to Kind.Json,
        "vision_sticker" to Kind.Json,
        "image_prompt" to Kind.Json,
    )

    private val settingKeys = listOf("角色=", "用户=", "群成员=", "人物=", "历史=", "表情包=")

    private val samplePattern = Regex("^[a-z0-9]+_[0-9]+\\.txt$")

    @Test
    fun allSamplesParseAsExpected() {
        val url = javaClass.classLoader?.getResource("parse_samples")
        assertNotNull("找不到样本库文件夹 parse_samples", url)
        val root = File(url!!.toURI())

        val problems = ArrayList<String>()
        var checked = 0
        var pending = 0

        for ((task, kind) in tasks) {
            val dir = File(root, task)
            if (!dir.isDirectory) {
                problems.add("缺少任务文件夹：$task")
                continue
            }
            val samples = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }.orEmpty().sortedBy { it.name }
            if (samples.isEmpty()) {
                if (File(dir, "待采集.pending").isFile) pending++ else problems.add("$task 没有样本，也没有待采集占位")
                continue
            }
            for (sample in samples) {
                checked++
                check(task, kind, sample)?.let { problems.add(it) }
            }
        }

        root.listFiles { f -> f.isDirectory }.orEmpty()
            .filter { it.name !in tasks }
            .forEach { problems.add("文件夹 ${it.name} 不在任务清单里") }

        println("解析样本库：已检查 $checked 个样本，$pending 个任务待采集")
        assertTrue(problems.joinToString("\n\n"), problems.isEmpty())
    }

    private fun check(task: String, kind: Kind, sample: File): String? {
        val label = "$task/${sample.name}"
        if (!samplePattern.matches(sample.name)) {
            return "$label 文件名要写成 模型家_序号.txt，比如 claude_1.txt"
        }
        val raw = sample.readText(Charsets.UTF_8)
        val expectFile = File(sample.parentFile, sample.name.removeSuffix(".txt") + ".expect")
        val expectLines = if (expectFile.isFile) expectFile.readLines(Charsets.UTF_8) else emptyList()
        val settings = expectLines.filter { line -> settingKeys.any { line.startsWith(it) } }
        val wanted = expectLines.filter { line -> settingKeys.none { line.startsWith(it) } }
            .map { it.trim() }.filter { it.isNotEmpty() }

        val actual = render(kind, raw, settings)
        if (!expectFile.isFile) {
            return "$label 没有期望文件，实际解析结果是：\n" + actual.joinToString("\n")
        }
        if (wanted == actual) return null
        return "$label 结果对不上。\n期望：\n" + wanted.joinToString("\n") +
            "\n实际：\n" + actual.joinToString("\n")
    }

    private fun setting(settings: List<String>, key: String): String? =
        settings.firstOrNull { it.startsWith("$key=") }?.substringAfter("=")?.trim()

    private fun listSetting(settings: List<String>, key: String): List<String>? =
        setting(settings, key)?.split(",", "，")?.map { it.trim() }?.filter { it.isNotEmpty() }

    private fun render(kind: Kind, raw: String, settings: List<String>): List<String> {
        val char = setting(settings, "角色") ?: "阿远"
        val user = setting(settings, "用户") ?: "小周"
        return when (kind) {
            is Kind.Chat -> {
                val history = settings.filter { it.startsWith("历史=") }.map {
                    val body = it.substringAfter("=")
                    HistoryLine(body.substringBefore(":").trim(), body.substringAfter(":").trim())
                }
                val stickers = settings.filter { it.startsWith("表情包=") }.map {
                    val body = it.substringAfter("=")
                    StickerInfo(body.substringBefore("|").trim(), body.substringAfter("|", "").trim().ifEmpty { null })
                }
                val ctx = if (kind.scene == ChatScene.GROUP) {
                    ChatContext.group(user, listSetting(settings, "群成员") ?: listOf("小林", "阿周"), history, stickers)
                } else {
                    ChatContext.single(kind.scene, char, user, history, stickers)
                }
                head(ChatArrayParser.parse(raw, ctx)) { list -> list.map { "消息=$it" } }
            }
            is Kind.Memory -> {
                val names = NameBook(listSetting(settings, "人物") ?: listOf(char, user))
                head(MemorySummaryParser.parse(raw, kind.summary, names)) { list -> list.map { "记忆=$it" } }
            }
            is Kind.Markup -> head(MarkupText.parse(raw, kind.spec)) { doc ->
                val out = ArrayList<String>()
                if (doc.preface.isNotEmpty()) out.add("前言=" + flat(doc.preface))
                for (b in doc.blocks) {
                    out.add("块=" + b.marker + "|" + (b.number ?: "") + "|" + flat(b.arg) + "|" + flat(b.body))
                }
                out
            }
            Kind.Json -> head(JsonReply.parse(raw)) { parsed ->
                val out = ArrayList<String>()
                if (parsed.truncated) out.add("截断=是")
                parsed.values.forEach { out.add("JSON=" + canon(it)) }
                out
            }
            Kind.Plain -> {
                val text = ReplyCleaner.clean(raw)
                when {
                    text.isBlank() -> listOf("结果=失败", "原因=" + FailReason.EMPTY)
                    ReplyCleaner.looksLikeRefusal(text) -> listOf("结果=失败", "原因=" + FailReason.REFUSAL)
                    else -> listOf("结果=成功", "正文=" + flat(text))
                }
            }
        }
    }

    private fun <T> head(r: ParseOutcome<T>, body: (T) -> List<String>): List<String> = when (r) {
        is ParseOutcome.Ok -> listOf(
            "结果=成功",
            "救回=" + (if (r.rescued) "是" else "否"),
            "丢掉=" + r.dropped,
        ) + body(r.value)
        is ParseOutcome.Failed -> listOf("结果=失败", "原因=" + r.reason)
    }

    private fun flat(s: String): String = s.replace("\r", "").replace("\n", "\\n")

    private fun canon(v: JsonValue): String = when (v) {
        is JsonObject -> v.fields.entries.joinToString(",", "{", "}") { "\"" + it.key + "\":" + canon(it.value) }
        is JsonArray -> v.items.joinToString(",", "[", "]") { canon(it) }
        is JsonString -> "\"" + flat(v.value) + "\""
        is JsonNumber -> numberText(v.value)
        is JsonBool -> v.value.toString()
        JsonNull -> "null"
    }
}
