package com.island.phone.net

import com.island.phone.ai.parse.FailReason
import com.island.phone.ai.parse.ParseOutcome
import kotlinx.coroutines.flow.Flow

// 一次请求的记录：用了哪一档、有没有降档、是不是靠容错救回、自动重试了几次（P2-4）
data class RequestRecord(
    val tier: FormatTier,
    val downgraded: Boolean,
    val rescued: Boolean,
    val retries: Int,
)

sealed interface GuardedResult<out T> {
    val record: RequestRecord

    data class Success<T>(val value: T, override val record: RequestRecord) : GuardedResult<T>

    // reason 为空表示不是回复内容的问题（网络、鉴权、地址等），这类失败不在这里重试
    data class Failed(
        val reason: FailReason?,
        val message: String,
        override val record: RequestRecord,
    ) : GuardedResult<Nothing>
}

// 失败后的降级和重试，依据《07_输出格式总表》第八部分第 3 条：
// 1. 解析层救得回就直接用（记一笔「救回」）；
// 2. 救不回：先看「自动重试」开关，开着才同档重试 1 次，关着直接失败，等用户手动重新生成；
// 3. 还不行：降一档再试 1 次，成功后通知调用方记住这个接口以后先用低档；纯文字档不再降；
// 4. 都不行：什么都不写，把失败原因交给界面去显示「重试」。
// 空回复归模型接口管，这里不专门处理，和其他失败走同一个流程。
class ReplyGuard(
    private val send: (ApiConfig, ChatRequest) -> Flow<ChatEvent>,
    private val autoRetry: suspend () -> Boolean,
    // 降档后成功了才调用：调用方把这个接口的档位记成更低的一档
    private val onDowngrade: (suspend (ApiConfig, FormatTier) -> Unit)? = null,
) {

    suspend fun <T> generate(
        config: ApiConfig,
        request: ChatRequest,
        parse: (String) -> ParseOutcome<T>,
    ): GuardedResult<T> {
        var current = config
        var retries = 0
        var downgraded = false
        while (true) {
            val tier = current.activeTier(request)
            when (val result = attempt(current, request, parse)) {
                is Attempt.Done -> {
                    if (downgraded) onDowngrade?.invoke(config, tier)
                    return GuardedResult.Success(
                        result.value,
                        RequestRecord(tier, downgraded, result.rescued, retries),
                    )
                }
                is Attempt.Broken -> return GuardedResult.Failed(
                    null,
                    result.message,
                    RequestRecord(tier, downgraded, false, retries),
                )
                is Attempt.Bad -> {
                    val failed = GuardedResult.Failed(
                        result.reason,
                        result.detail,
                        RequestRecord(tier, downgraded, false, retries),
                    )
                    if (!autoRetry()) return failed
                    when (retries) {
                        0 -> retries = 1
                        1 -> {
                            val next = lowerTier(tier) ?: return failed
                            current = current.copy(formatTier = next)
                            downgraded = true
                            retries = 2
                        }
                        else -> return failed
                    }
                }
            }
        }
    }

    private fun lowerTier(tier: FormatTier): FormatTier? = when (tier) {
        FormatTier.STRUCTURED -> FormatTier.JSON_MODE
        FormatTier.JSON_MODE -> FormatTier.PLAIN
        else -> null
    }

    private suspend fun <T> attempt(
        config: ApiConfig,
        request: ChatRequest,
        parse: (String) -> ParseOutcome<T>,
    ): Attempt<T> {
        val text = StringBuilder()
        try {
            send(config, request).collect {
                when (it) {
                    is ChatEvent.Delta -> text.append(it.text)
                    // 网络层从头重来时，之前收到的半截要清掉，不然会重复
                    is ChatEvent.Retrying -> text.setLength(0)
                    is ChatEvent.Done -> Unit
                }
            }
        } catch (e: ApiException) {
            val message = e.message.orEmpty()
            return if (e.kind == ApiErrorKind.EMPTY) Attempt.Bad(FailReason.EMPTY, message) else Attempt.Broken(message)
        }
        return when (val outcome = parse(text.toString())) {
            is ParseOutcome.Ok -> Attempt.Done(outcome.value, outcome.rescued)
            is ParseOutcome.Failed -> Attempt.Bad(outcome.reason, outcome.detail)
        }
    }

    private sealed interface Attempt<out T> {
        class Done<T>(val value: T, val rescued: Boolean) : Attempt<T>
        class Bad(val reason: FailReason, val detail: String) : Attempt<Nothing>
        class Broken(val message: String) : Attempt<Nothing>
    }
}
