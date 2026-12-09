package com.island.phone.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

// 向量请求：把一批文字交给向量接口，拿回一批向量。目前只支持 OpenAI 兼容格式。
// 返回的向量个数、顺序都会核对，对不上就报错，不会交出残缺的结果。
class EmbeddingClient(private val client: OkHttpClient = HttpClients.shared) {

    suspend fun embed(config: ApiConfig, texts: List<String>): List<FloatArray> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()
        if (config.format != ApiFormat.OPENAI) {
            throw ApiException(ApiErrorKind.BAD_REQUEST, null, "向量目前只支持 OpenAI 兼容格式")
        }
        val body = JSONObject()
            .put("model", config.model)
            .put("input", JSONArray(texts))
        if (config.dimensions > 0) body.put("dimensions", config.dimensions)

        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}") + config.extraHeaders
        val httpRequest = try {
            buildPost(completeEndpointUrl(config.baseUrl, "/embeddings"), body, headers)
        } catch (e: IllegalArgumentException) {
            throw ApiException(ApiErrorKind.BAD_URL, null, "接口地址不正确")
        }

        val http = client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()
        val call = http.newCall(httpRequest)
        val hook = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            val raw = try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw httpError(resp)
                    resp.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw mapIoError(e)
            }
            readVectors(raw, texts.size)
        } finally {
            hook?.dispose()
        }
    }

    private fun readVectors(raw: String, expected: Int): List<FloatArray> {
        val root = parseJson(raw)
        errorFromJson(root)?.let { throw it }
        val list = root.optJSONArray("data") ?: throw ApiException(ApiErrorKind.EMPTY, null, "没有返回向量")
        if (list.length() != expected) {
            throw ApiException(ApiErrorKind.PARSE, null, "返回的向量条数对不上")
        }
        val slots = arrayOfNulls<FloatArray>(expected)
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: throw ApiException(ApiErrorKind.PARSE, null, "向量数据看不懂")
            val index = if (item.has("index")) item.optInt("index", i) else i
            val numbers = item.optJSONArray("embedding") ?: throw ApiException(ApiErrorKind.PARSE, null, "向量数据看不懂")
            if (index !in 0 until expected || slots[index] != null) {
                throw ApiException(ApiErrorKind.PARSE, null, "向量顺序对不上")
            }
            // 缺的数字会变成 NaN，后面的核对会把这样的向量挡掉
            slots[index] = FloatArray(numbers.length()) { numbers.optDouble(it).toFloat() }
        }
        return slots.map { it ?: throw ApiException(ApiErrorKind.PARSE, null, "向量顺序对不上") }
    }

    private fun httpError(response: Response): ApiException {
        val raw = runCatching { response.body?.string().orEmpty().take(2000) }.getOrDefault("")
        val message = extractErrorMessage(raw) ?: raw.ifBlank { response.message }
        val retryAfter = response.header("Retry-After")?.toLongOrNull()?.times(1000)?.coerceAtMost(15_000L)
        return ApiException(kindForStatus(response.code), response.code, message, retryAfter)
    }

    private fun mapIoError(e: IOException): ApiException = when (e) {
        is SocketTimeoutException -> ApiException(ApiErrorKind.TIMEOUT, null, "连接超时")
        is UnknownHostException -> ApiException(ApiErrorKind.NETWORK, null, "找不到服务器，请检查网络或接口地址")
        else -> ApiException(ApiErrorKind.NETWORK, null, e.message ?: "网络中断")
    }
}
