package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.embed.VectorCodec
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.net.EmbeddingClient
import kotlin.coroutines.cancellation.CancellationException

// 把检索词送去向量接口算成向量。任何一步不行（没配接口、没网、返回的向量不能用）都返回空，
// 调用方就只靠关键词找，不影响聊天，也不抛错
class QueryEmbedder(
    private val apiStore: ApiStore,
    private val client: EmbeddingClient = EmbeddingClient(),
) {
    suspend fun embed(text: String): QueryVector? {
        if (text.isBlank()) return null
        val config = apiStore.configFor(ApiKind.VECTOR) ?: return null
        if (config.baseUrl.isBlank() || config.model.isBlank()) return null
        val clipped = if (config.maxChars > 0 && text.length > config.maxChars) text.take(config.maxChars) else text
        return try {
            val vector = client.embed(config, listOf(clipped)).firstOrNull()
            if (vector == null || !VectorCodec.isUsable(vector)) null else QueryVector(config.model, vector)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
