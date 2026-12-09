package com.island.phone.ai.memory.summarize

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.ai.parse.MemoryCommitment
import com.island.phone.ai.parse.MemoryEventTime
import com.island.phone.ai.parse.PersonRef
import org.json.JSONArray
import org.json.JSONObject

// 任务队列里 payload 的写法。队列里有两种任务，靠 stage 区分：
// summarize：总结失败了，等重试，里面是原来的那份输入；
// candidates：总结成功、校验通过的候选，等 P6-6 的写入那一步来取，里面是输入加候选；
// rejected：提交时被拒收，只留一笔原因，不会重试。
object MemoryTaskPayload {
    const val STAGE_SUMMARIZE = "summarize"
    const val STAGE_CANDIDATES = "candidates"
    const val STAGE_REJECTED = "rejected"

    fun stageOf(payload: String): String? =
        runCatching { JSONObject(payload).optString("stage").ifEmpty { null } }.getOrNull()

    fun forRetry(input: MemoryInput, userPersonaId: Long?): String =
        JSONObject()
            .put("stage", STAGE_SUMMARIZE)
            .put("input", inputToJson(input))
            .put("userPersonaId", userPersonaId ?: -1L)
            .toString()

    fun forRejected(input: MemoryInput): String =
        JSONObject()
            .put("stage", STAGE_REJECTED)
            .put("input", inputToJson(input))
            .toString()

    fun forCandidates(input: MemoryInput, candidates: List<MemoryCandidate>, rescued: Boolean): String {
        val array = JSONArray()
        candidates.forEach { array.put(candidateToJson(it)) }
        return JSONObject()
            .put("stage", STAGE_CANDIDATES)
            .put("input", inputToJson(input))
            .put("rescued", rescued)
            .put("candidates", array)
            .toString()
    }

    // 重试任务里取出原来的输入和人设编号；读不出来返回空
    fun readRetry(payload: String): Pair<MemoryInput, Long?>? = runCatching {
        val o = JSONObject(payload)
        val persona = o.optLong("userPersonaId", -1L)
        inputFromJson(o.getJSONObject("input")) to persona.takeIf { it >= 0 }
    }.getOrNull()

    // 候选任务里取出输入和全部候选；读不出来返回空
    fun readCandidates(payload: String): Pair<MemoryInput, List<MemoryCandidate>>? = runCatching {
        val o = JSONObject(payload)
        val array = o.getJSONArray("candidates")
        val list = (0 until array.length()).map { candidateFromJson(array.getJSONObject(it)) }
        inputFromJson(o.getJSONObject("input")) to list
    }.getOrNull()

    fun inputToJson(i: MemoryInput): JSONObject {
        val o = JSONObject()
            .put("sourceApp", i.sourceApp)
            .put("scene", i.scene)
            .put("taskKey", i.taskKey)
            .put("ownerScope", i.ownerScope)
            .put("ownerId", i.ownerId)
            .put("sourceKey", i.sourceKey)
            .put("fromRecordId", i.fromRecordId)
            .put("toRecordId", i.toRecordId)
            .put("startTime", i.startTime)
            .put("endTime", i.endTime)
            .put("allowMemory", i.allowMemory)
            .put("summaryGroup", i.summaryGroup)
            .put("hasUserKeep", i.hasUserKeep)
        i.manualText?.let { o.put("manualText", it) }
        return o
    }

    fun inputFromJson(o: JSONObject): MemoryInput = MemoryInput(
        sourceApp = o.getString("sourceApp"),
        scene = o.getString("scene"),
        taskKey = o.getString("taskKey"),
        ownerScope = o.getInt("ownerScope"),
        ownerId = o.getLong("ownerId"),
        sourceKey = o.getString("sourceKey"),
        fromRecordId = o.getLong("fromRecordId"),
        toRecordId = o.getLong("toRecordId"),
        startTime = o.getLong("startTime"),
        endTime = o.getLong("endTime"),
        allowMemory = o.optBoolean("allowMemory", true),
        summaryGroup = o.optString("summaryGroup").ifEmpty { o.getString("taskKey") },
        hasUserKeep = o.optBoolean("hasUserKeep", false),
        manualText = if (o.has("manualText") && !o.isNull("manualText")) o.getString("manualText") else null,
    )

    fun candidateToJson(c: MemoryCandidate): JSONObject {
        val time = JSONObject()
            .put("precision", c.eventTime.precision)
            .put("basis", c.eventTime.basis)
        c.eventTime.start?.let { time.put("start", it) }
        c.eventTime.end?.let { time.put("end", it) }

        val people = JSONArray()
        c.people.forEach { p ->
            val one = JSONObject().put("name", p.name)
            p.id?.let { one.put("id", it) }
            people.put(one)
        }

        val o = JSONObject()
            .put("memoryType", c.memoryType)
            .put("content", c.content)
            .put("eventTime", time)
            .put("people", people)
            .put("importance", c.importance)
            .put("confidence", c.confidence)
            .put("confidenceGuessed", c.confidenceGuessed)
            .put("isCommitment", c.isCommitment)
            .put("topics", JSONArray(c.topics))
            .put("uncertainties", JSONArray(c.uncertainties))
        c.feeling?.let { o.put("feeling", it) }
        c.commitment?.let { box ->
            val one = JSONObject().put("description", box.description)
            box.dueAt?.let { one.put("dueAt", it) }
            o.put("commitment", one)
        }
        return o
    }

    fun candidateFromJson(o: JSONObject): MemoryCandidate {
        val t = o.getJSONObject("eventTime")
        val peopleArray = o.getJSONArray("people")
        val people = (0 until peopleArray.length()).map { i ->
            val p = peopleArray.getJSONObject(i)
            PersonRef(p.getString("name"), if (p.has("id") && !p.isNull("id")) p.getString("id") else null)
        }
        val commitment = if (o.has("commitment") && !o.isNull("commitment")) {
            val c = o.getJSONObject("commitment")
            MemoryCommitment(
                c.getString("description"),
                if (c.has("dueAt") && !c.isNull("dueAt")) c.getString("dueAt") else null,
            )
        } else {
            null
        }
        return MemoryCandidate(
            memoryType = o.getString("memoryType"),
            content = o.getString("content"),
            feeling = if (o.has("feeling") && !o.isNull("feeling")) o.getString("feeling") else null,
            eventTime = MemoryEventTime(
                start = if (t.has("start") && !t.isNull("start")) t.getString("start") else null,
                end = if (t.has("end") && !t.isNull("end")) t.getString("end") else null,
                precision = t.optString("precision", "unknown"),
                basis = t.optString("basis", "unknown"),
            ),
            people = people,
            importance = o.getInt("importance"),
            confidence = o.getDouble("confidence"),
            confidenceGuessed = o.optBoolean("confidenceGuessed", false),
            isCommitment = o.optBoolean("isCommitment", false),
            commitment = commitment,
            topics = stringList(o.optJSONArray("topics")),
            uncertainties = stringList(o.optJSONArray("uncertainties")),
        )
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { array.optString(it) }
    }
}
