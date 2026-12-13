package com.island.phone.app.chat.conversation.reply

import com.island.phone.data.db.MessageKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

// 打字过程里的一小段：多久（毫秒），这段时间顶栏显不显示「正在输入」
class TypingStep(val ms: Long, val showTyping: Boolean)

// 哪些会话的对方正停着没打字（犹豫、想措辞），导航栏据此先把「正在输入」收起来
object TypingHint {
    private val _paused = MutableStateFlow<Set<Long>>(emptySet())
    val paused: StateFlow<Set<Long>> = _paused.asStateFlow()

    fun set(conversationId: Long, pausing: Boolean) {
        _paused.update { if (pausing) it + conversationId else it - conversationId }
    }
}

// 从这句话的用词和标点看出的情绪：平常、犹豫、认真、激动、生气、冷淡
enum class TypingMood(val speed: Double) {
    NORMAL(1.0),
    HESITANT(1.4),
    SERIOUS(1.25),
    EXCITED(0.6),
    ANGRY(0.65),
    COLD(1.0),
}

// 模拟真人打字：字数决定手上要打多久，情绪决定快慢和怎么停顿，每次再带一点随机
object TypingPace {
    // 撤回之前停一下，让人来得及看见原来那条
    const val RECALL_MS = 1500L

    // 这一轮第一条之前已经等过模型了，最多再停这么久
    private const val FIRST_MAX_MS = 3500L

    // 单条最长
    private const val MAX_MS = 20000L

    private val HESITANT_STARTS = listOf(
        "呃", "额，", "那个，", "嗯，", "就是说", "怎么说", "要不", "可能", "也许", "我想想", "让我想想",
    )
    private val COLD_WORDS = setOf(
        "哦", "喔", "嗯", "行", "行吧", "好吧", "呵", "呵呵", "随便", "随你", "知道了",
    )
    private val SERIOUS_WORDS = listOf(
        "对不起", "抱歉", "喜欢你", "爱你", "想你", "难过", "害怕", "分手", "认真的", "其实我", "舍不得",
    )
    private val ANGRY_WORDS = listOf("滚", "闭嘴", "烦死", "气死", "有病", "你什么意思", "凭什么", "够了", "别烦")

    fun moodOf(text: String): TypingMood {
        val line = text.trim()
        val bare = line.trimEnd('。', '.', '，', ',', '~', '～', ' ')
        return when {
            "…" in line || "..." in line || HESITANT_STARTS.any { line.startsWith(it) } -> TypingMood.HESITANT
            bare in COLD_WORDS -> TypingMood.COLD
            SERIOUS_WORDS.any { it in line } -> TypingMood.SERIOUS
            ANGRY_WORDS.any { it in line } -> TypingMood.ANGRY
            listOf("！", "!", "哈哈", "啊啊", "？？", "??").any { it in line } -> TypingMood.EXCITED
            else -> TypingMood.NORMAL
        }
    }

    // typed：是不是一个字一个字打出来的话（文字、引用回复）
    fun plan(
        kind: Int,
        text: String,
        typed: Boolean,
        first: Boolean,
        random: Random = Random.Default,
    ): List<TypingStep> {
        val steps = mutableListOf<TypingStep>()
        fun pause(from: Long, to: Long) {
            steps += TypingStep(random.nextLong(from, to), false)
        }
        fun type(ms: Double) {
            steps += TypingStep(ms.toLong().coerceAtLeast(300L), true)
        }

        val spoken = typed || kind == MessageKind.VOICE
        val mood = if (spoken) moodOf(text) else TypingMood.NORMAL

        // 上一条发完，到开始弄下一条之间的空档
        if (!first) {
            if (mood == TypingMood.EXCITED || mood == TypingMood.ANGRY) pause(150, 450) else pause(400, 1300)
        }

        when {
            kind == MessageKind.STICKER -> type(random.nextLong(700, 1800).toDouble())
            kind == MessageKind.IMAGE -> type(random.nextLong(1800, 3800).toDouble())
            !spoken -> type(random.nextLong(1200, 2600).toDouble())
            else -> {
                val length = units(text)
                val total = (400 + length * 230) * mood.speed * random.nextDouble(0.8, 1.25)
                when (mood) {
                    // 想说又没说：打一点停一下，再打一点
                    TypingMood.HESITANT -> {
                        pause(600, 1800)
                        type(total * 0.35)
                        pause(900, 2500)
                        type(total * 0.4)
                        if (length > 6 && random.nextBoolean()) pause(600, 1600)
                        type(total * 0.25)
                    }
                    // 认真的话：先想一会儿，有时删掉重打
                    TypingMood.SERIOUS -> {
                        pause(1000, 2800)
                        type(total * 0.6)
                        if (random.nextDouble() < 0.6) {
                            pause(800, 2000)
                            type(total * 0.6)
                        } else {
                            type(total * 0.4)
                        }
                    }
                    // 冷淡：晾你一会儿，再随手回一个
                    TypingMood.COLD -> {
                        pause(1500, 4000)
                        type(total)
                    }
                    // 其余：长话在半句之间偶尔停下来想一想
                    else -> {
                        val parts = text.split('，', '。', '！', '？', '；', ',', '!', '?', ';')
                            .count { it.isNotBlank() }
                        if (length > 18 && parts > 1) {
                            repeat(parts) { index ->
                                if (index > 0 && random.nextDouble() < 0.45) pause(500, 1400)
                                type(total / parts)
                            }
                        } else {
                            type(total)
                        }
                    }
                }
            }
        }

        // 超过上限就按比例压短，节奏不变
        val limit = if (first) FIRST_MAX_MS else MAX_MS
        val sum = steps.sumOf { it.ms }
        return if (sum <= limit) steps else steps.map { TypingStep(it.ms * limit / sum, it.showTyping) }
    }

    // 汉字、全角符号算 1 个，英文字母、数字这类算半个
    private fun units(text: String): Double = text.sumOf { if (it.code < 128) 0.5 else 1.0 }
}
