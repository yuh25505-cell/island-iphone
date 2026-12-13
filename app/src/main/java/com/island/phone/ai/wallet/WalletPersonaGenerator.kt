package com.island.phone.ai.wallet

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.island.phone.IslandApplication
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.repo.DraftFlow
import com.island.phone.data.repo.DraftSource
import com.island.phone.data.repo.WalletDraft
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.net.ChatEvent
import com.island.phone.net.ChatMessage
import com.island.phone.net.ChatRequest
import com.island.phone.net.ChatRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

// 按角色人设和关系设定算这个角色的钱包，走「聊天」接口。离开钱包页也会继续算完
object WalletGeneration {
    val running = mutableStateListOf<Long>()
    val message = mutableStateOf("")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(app: IslandApplication, character: CharacterEntity) {
        if (character.id in running) return
        running.add(character.id)
        scope.launch {
            try {
                val config = ApiStore(app).configFor(ApiKind.CHAT)
                if (config == null || config.baseUrl.isBlank() || config.model.isBlank()) {
                    message.value = "还没配置聊天接口"
                } else {
                    val reply = StringBuilder()
                    withContext(Dispatchers.IO) {
                        app.chatClient.chat(
                            config = config,
                            request = ChatRequest(messages = listOf(ChatMessage(ChatRole.USER, prompt(character)))),
                            record = false,
                        ).collect { event ->
                            when (event) {
                                is ChatEvent.Delta -> reply.append(event.text)
                                is ChatEvent.Retrying -> reply.setLength(0)
                                is ChatEvent.Done -> Unit
                            }
                        }
                    }
                    val draft = parse(reply.toString())
                    if (draft == null) {
                        message.value = "生成失败"
                    } else {
                        app.walletRepository.replace(WalletOwner(WalletOwner.CHARACTER, character.id), draft)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = "生成失败"
            } finally {
                running.remove(character.id)
            }
        }
    }

    private fun prompt(c: CharacterEntity): String = buildString {
        append("这一次：按下面这个角色的人设和家庭经济情况，写出这个角色现在的钱包。金额单位是元，要符合身份、职业、年龄、家境。")
        append("经济来源写这个角色的钱从哪里来，收支写近期真实会发生的几笔。\n")
        append("只输出一个 JSON 对象，前后不写任何字，不包代码块。\n")
        append("{\"economy\":\"一句话家庭经济情况\",\"balance\":余额数字,")
        append("\"sources\":[{\"name\":\"来源\",\"amount\":数字,\"cycle\":\"多久一次\"}],")
        append("\"flows\":[{\"title\":\"名目\",\"amount\":收入为正支出为负的数字,\"days_ago\":几天前}]}\n\n")
        append("角色名字：").append(c.name).append('\n')
        append("人设：").append(c.persona).append('\n')
        append("关系设定：").append(c.relationship).append('\n')
        append("现在的人生阶段：").append(c.lifeStageSummary)
    }

    private fun cents(value: Double): Long? {
        if (value.isNaN() || value.isInfinite() || kotlin.math.abs(value) > 1e12) return null
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).movePointRight(2).toLong()
    }

    private fun parse(text: String): WalletDraft? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull() ?: return null
        val balance = cents(json.optDouble("balance")) ?: return null
        val sources = ArrayList<DraftSource>()
        json.optJSONArray("sources")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                val amount = cents(o.optDouble("amount")) ?: continue
                if (name.isNotEmpty()) sources.add(DraftSource(name, amount, o.optString("cycle").trim()))
            }
        }
        val flows = ArrayList<DraftFlow>()
        json.optJSONArray("flows")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val amount = cents(o.optDouble("amount")) ?: continue
                if (title.isNotEmpty() && amount != 0L) {
                    flows.add(DraftFlow(title, amount, o.optInt("days_ago").coerceIn(0, 3650)))
                }
            }
        }
        return WalletDraft(json.optString("economy").trim(), balance, sources, flows)
    }
}
