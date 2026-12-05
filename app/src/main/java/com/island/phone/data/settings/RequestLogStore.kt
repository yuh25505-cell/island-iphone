package com.island.phone.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.island.phone.net.RequestRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// 开发者页里每次请求的一条记录：哪个场景、哪个任务、哪个角色；回复回来以后补上档位、有没有降档、是不是靠容错救回、重试几次（P2-4）。
// 只有「保存发送内容」打开时才写
data class RequestLogEntry(
    val requestId: String,
    val scene: String,
    val taskKey: String,
    val characterName: String,
    val tier: String = "",
    val downgraded: Boolean = false,
    val rescued: Boolean = false,
    val retries: Int = 0,
    val hasRecord: Boolean = false,
)

// 记录的存取格式和增减规则。纯文字进出，测试里直接跑
object RequestLogCodec {
    const val CAP = 20
    private const val FIELD = '\u001F'

    fun encode(list: List<RequestLogEntry>): String =
        list.joinToString("\n") { e ->
            listOf(
                clean(e.requestId),
                clean(e.scene),
                clean(e.taskKey),
                clean(e.characterName),
                clean(e.tier),
                flag(e.downgraded),
                flag(e.rescued),
                e.retries.toString(),
                flag(e.hasRecord),
            ).joinToString(FIELD.toString())
        }

    fun decode(text: String?): List<RequestLogEntry> {
        if (text.isNullOrBlank()) return emptyList()
        return text.split('\n').mapNotNull { line ->
            val p = line.split(FIELD)
            if (p.size != 9) {
                null
            } else {
                try {
                    RequestLogEntry(
                        requestId = p[0],
                        scene = p[1],
                        taskKey = p[2],
                        characterName = p[3],
                        tier = p[4],
                        downgraded = p[5] == "1",
                        rescued = p[6] == "1",
                        retries = p[7].toInt(),
                        hasRecord = p[8] == "1",
                    )
                } catch (e: NumberFormatException) {
                    null
                }
            }
        }
    }

    // 新的放最前面，同一个请求只留一条，最多留 CAP 条
    fun add(list: List<RequestLogEntry>, entry: RequestLogEntry, cap: Int = CAP): List<RequestLogEntry> =
        (listOf(entry) + list.filter { it.requestId != entry.requestId }).take(cap)

    // 回复回来以后，把请求记录补到对应那一条上
    fun attach(list: List<RequestLogEntry>, requestId: String, record: RequestRecord): List<RequestLogEntry> =
        list.map {
            if (it.requestId == requestId) {
                it.copy(
                    tier = record.tier.key,
                    downgraded = record.downgraded,
                    rescued = record.rescued,
                    retries = record.retries,
                    hasRecord = true,
                )
            } else {
                it
            }
        }

    private fun flag(b: Boolean) = if (b) "1" else "0"

    private fun clean(s: String) = s.replace('\n', ' ').replace('\r', ' ').replace(FIELD, ' ')
}

private val requestLogKey = stringPreferencesKey("request_log")

// 请求记录存在设置文件里，跟着导出导入备份走
class RequestLogStore(private val context: Context) {

    val entries: Flow<List<RequestLogEntry>> =
        context.settingsDataStore.data.map { RequestLogCodec.decode(it[requestLogKey]) }

    suspend fun get(requestId: String): RequestLogEntry? = entries.first().firstOrNull { it.requestId == requestId }

    suspend fun add(entry: RequestLogEntry) {
        context.settingsDataStore.edit {
            it[requestLogKey] = RequestLogCodec.encode(RequestLogCodec.add(RequestLogCodec.decode(it[requestLogKey]), entry))
        }
    }

    suspend fun attach(requestId: String, record: RequestRecord) {
        context.settingsDataStore.edit {
            it[requestLogKey] = RequestLogCodec.encode(RequestLogCodec.attach(RequestLogCodec.decode(it[requestLogKey]), requestId, record))
        }
    }

    suspend fun clear() {
        context.settingsDataStore.edit { it.remove(requestLogKey) }
    }
}
