package com.island.phone.net

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

// size、quality 为空表示不传。negative 为空表示没有负面提示词
data class ImageRequest(
    val prompt: String,
    val negative: String = "",
    val size: String = "",
    val quality: String = "",
)

// OpenAI 没有单独的负面提示词这一项，只能把它写进提示词里；只有硅基流动这类自带负面提示词的接口，才用它自己的专门一项
internal fun mergeNegativePrompt(prompt: String, negative: String): String {
    val n = negative.trim()
    if (n.isEmpty()) return prompt
    return prompt.trimEnd() + "\n\nAvoid the following, they must not appear in the image: " + n
}

// 质量只在认得的模型上传：gpt-image 用 low/medium/high，dall-e-3 用 standard/hd，其他模型不传，免得被接口拒绝
internal fun resolveImageQuality(model: String, quality: String): String? {
    val q = quality.trim().lowercase()
    if (q.isEmpty()) return null
    val m = model.lowercase()
    return when {
        m.contains("gpt-image") -> q
        m.contains("dall-e-3") -> if (q == "high") "hd" else "standard"
        else -> null
    }
}

class ImageClient(private val client: OkHttpClient = HttpClients.shared) {

    // 生成一张图，返回图片的原始数据。图片不会被保存，要不要存由调用方决定
    suspend fun generate(config: ApiConfig, request: ImageRequest): ByteArray = withContext(Dispatchers.IO) {
        if (config.format != ApiFormat.OPENAI) {
            throw ApiException(ApiErrorKind.BAD_REQUEST, null, "生图目前只支持 OpenAI 兼容格式")
        }
        val ownNegativeField = config.baseUrl.contains("siliconflow", ignoreCase = true)
        val negative = request.negative.trim()
        val prompt = if (negative.isNotEmpty() && !ownNegativeField) {
            mergeNegativePrompt(request.prompt, negative)
        } else {
            request.prompt
        }
        val body = org.json.JSONObject()
            .put("model", config.model)
            .put("prompt", prompt)
        if (negative.isNotEmpty() && ownNegativeField) body.put("negative_prompt", negative)
        val size = request.size.trim()
        if (size.isNotEmpty()) body.put(if (ownNegativeField) "image_size" else "size", size)
        resolveImageQuality(config.model, request.quality)?.let { body.put("quality", it) }

        val headers = mapOf("Authorization" to "Bearer ${config.apiKey}") + config.extraHeaders
        val httpRequest = try {
            buildPost(completeEndpointUrl(config.baseUrl, "/images/generations"), body, headers)
        } catch (e: IllegalArgumentException) {
            throw ApiException(ApiErrorKind.BAD_URL, null, "接口地址不正确")
        }

        val http = client.newBuilder()
            .readTimeout(180, TimeUnit.SECONDS)
            .callTimeout(200, TimeUnit.SECONDS)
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
            readImage(http, raw)
        } finally {
            hook?.dispose()
        }
    }

    // 接口有的直接给图片数据（b64_json），有的给一个图片地址（url），两种都认
    private fun readImage(http: OkHttpClient, raw: String): ByteArray {
        val root = parseJson(raw)
        errorFromJson(root)?.let { throw it }
        val list = root.optJSONArray("data") ?: root.optJSONArray("images")
        val first = list?.optJSONObject(0) ?: throw ApiException(ApiErrorKind.EMPTY, null, "没有返回图片")

        val b64 = first.textOrNull("b64_json") ?: first.textOrNull("b64")
        if (b64 != null) {
            return try {
                Base64.decode(b64.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                throw ApiException(ApiErrorKind.PARSE, null, "图片数据看不懂")
            }
        }

        val url = first.textOrNull("url") ?: throw ApiException(ApiErrorKind.EMPTY, null, "没有返回图片")
        val download = try {
            Request.Builder().url(url).get().build()
        } catch (e: IllegalArgumentException) {
            throw ApiException(ApiErrorKind.PARSE, null, "图片地址看不懂")
        }
        try {
            http.newCall(download).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException(ApiErrorKind.NETWORK, resp.code, "图片下载失败")
                return resp.body?.bytes() ?: throw ApiException(ApiErrorKind.EMPTY, null, "没有返回图片")
            }
        } catch (e: IOException) {
            throw mapIoError(e)
        }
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
