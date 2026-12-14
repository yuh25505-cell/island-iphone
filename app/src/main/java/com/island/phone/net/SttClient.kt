package com.island.phone.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

// 语音转文字（P9-1g）：把一段录音交给「语音转文字」接口，拿回文字。目前只支持 OpenAI 兼容格式（/audio/transcriptions）。录音不会被改动或删除
class SttClient(private val client: OkHttpClient = HttpClients.shared) {

    suspend fun transcribe(config: ApiConfig, file: File): String = withContext(Dispatchers.IO) {
        if (config.format != ApiFormat.OPENAI) {
            throw ApiException(ApiErrorKind.BAD_REQUEST, null, "语音转文字目前只支持 OpenAI 兼容格式")
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", config.model)
            .addFormDataPart("response_format", "json")
            .addFormDataPart("file", file.name, file.asRequestBody("audio/mp4".toMediaType()))
            .build()
        val httpRequest = try {
            val builder = Request.Builder()
                .url(completeEndpointUrl(config.baseUrl, "/audio/transcriptions"))
                .post(body)
            if (config.apiKey.isNotBlank()) builder.header("Authorization", "Bearer ${config.apiKey}")
            config.extraHeaders.forEach { (name, value) -> builder.header(name, value) }
            builder.build()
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
            readText(raw)
        } finally {
            hook?.dispose()
        }
    }

    private fun readText(raw: String): String {
        val root = parseJson(raw)
        errorFromJson(root)?.let { throw it }
        val text = root.textOrNull("text")?.trim().orEmpty()
        if (text.isEmpty()) throw ApiException(ApiErrorKind.EMPTY, null, "没有听出文字")
        return text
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
