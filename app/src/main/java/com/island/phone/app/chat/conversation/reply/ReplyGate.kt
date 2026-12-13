package com.island.phone.app.chat.conversation.reply

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * P9-1c 回复的“总闸门”：同一个会话同一时间只跑一个请求，支持停止，记住失败（供“重试”按钮用）。
 * 传进来的 scope 要活得比页面久，切页面才不会丢回复。
 */
class ReplyGate<K : Any>(private val scope: CoroutineScope) {
    private val jobs = HashMap<K, Job>()

    private val _running = MutableStateFlow<Set<K>>(emptySet())
    val running: StateFlow<Set<K>> = _running.asStateFlow()

    private val _failures = MutableStateFlow<Map<K, String>>(emptyMap())
    val failures: StateFlow<Map<K, String>> = _failures.asStateFlow()

    /** 已经有回复在跑时返回 false。request 失败时直接抛异常。 */
    @Synchronized
    fun start(id: K, request: suspend () -> Unit): Boolean {
        if (id in jobs) return false
        clearFailure(id)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _failures.update { it + (id to (e.message ?: e.javaClass.simpleName)) }
            }
        }
        jobs[id] = job
        _running.update { it + id }
        job.invokeOnCompletion { finish(id, job) }
        job.start()
        return true
    }

    /** “停止”按钮：界面上立刻变回“回复”，后台那一路随后掐断，不用等它自己收尾。 */
    @Synchronized
    fun stop(id: K) {
        val job = jobs.remove(id) ?: return
        _running.update { it - id }
        job.cancel()
    }

    /** 我又发了新消息时调用，旧的失败记录清掉。 */
    fun clearFailure(id: K) {
        _failures.update { it - id }
    }

    @Synchronized
    private fun finish(id: K, job: Job) {
        if (jobs[id] !== job) return
        jobs.remove(id)
        _running.update { it - id }
    }
}
