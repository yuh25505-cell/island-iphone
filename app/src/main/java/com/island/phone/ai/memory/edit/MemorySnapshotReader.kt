package com.island.phone.ai.memory.edit

import com.island.phone.data.db.memory.MemoryRecordEntity
import org.json.JSONObject

// 把 MemorySnapshot.toJson 存下的旧版本读回成一条记忆，给「撤销」用。
// 读不出来就返回空，不报错。用的是安卓自带的 JSON 工具，所以只在手机上跑
object MemorySnapshotReader {

    fun fromJson(json: String): MemoryRecordEntity? = try {
        read(JSONObject(json))
    } catch (e: Exception) {
        null
    }

    private fun read(o: JSONObject): MemoryRecordEntity = MemoryRecordEntity(
        id = o.getLong("id"),
        ownerScope = o.getInt("ownerScope"),
        ownerId = o.getLong("ownerId"),
        visibility = o.getInt("visibility"),
        sourceApp = o.getString("sourceApp"),
        sourceType = o.getString("sourceType"),
        eventTimeStart = longOrNull(o, "eventTimeStart"),
        eventTimeEnd = longOrNull(o, "eventTimeEnd"),
        recordedAt = o.getLong("recordedAt"),
        updatedAt = o.getLong("updatedAt"),
        timePrecision = o.getInt("timePrecision"),
        timezone = o.getString("timezone"),
        content = o.getString("content"),
        summary = o.getString("summary"),
        peopleIds = o.optString("peopleIds", "[]"),
        placeIds = o.optString("placeIds", "[]"),
        topicTags = o.optString("topicTags", "[]"),
        importance = o.getInt("importance"),
        confidence = o.getDouble("confidence"),
        memoryType = o.getInt("memoryType"),
        status = o.getInt("status"),
        validFrom = longOrNull(o, "validFrom"),
        validTo = longOrNull(o, "validTo"),
        embeddingModelId = textOrNull(o, "embeddingModelId"),
        embeddingVersion = o.optInt("embeddingVersion", 0),
        contentHash = o.getString("contentHash"),
        supersedesId = longOrNull(o, "supersedesId"),
        relatedMemoryIds = o.optString("relatedMemoryIds", "[]"),
        editedByUser = o.optBoolean("editedByUser", false),
        version = o.optInt("version", 1),
        feeling = textOrNull(o, "feeling"),
        timeBasis = o.optString("timeBasis", ""),
        rawTimeText = textOrNull(o, "rawTimeText"),
        needsCalendarLink = o.optBoolean("needsCalendarLink", false),
        commitmentData = textOrNull(o, "commitmentData"),
        uncertainty = textOrNull(o, "uncertainty"),
    )

    private fun longOrNull(o: JSONObject, key: String): Long? =
        if (!o.has(key) || o.isNull(key)) null else o.getLong(key)

    private fun textOrNull(o: JSONObject, key: String): String? =
        if (!o.has(key) || o.isNull(key)) null else o.getString(key)
}
