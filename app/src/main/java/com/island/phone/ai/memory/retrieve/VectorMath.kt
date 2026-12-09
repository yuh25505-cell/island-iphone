package com.island.phone.ai.memory.retrieve

import java.util.PriorityQueue
import kotlin.math.sqrt

// 一个候选：记忆编号和得分
data class Scored(val id: Long, val score: Double)

// 向量计算，纯计算
object VectorMath {

    // 余弦相似度，长度对不上或有一边全零返回 NaN，调用方跳过
    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return Double.NaN
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            na += x * x
            nb += y * y
        }
        if (na == 0.0 || nb == 0.0) return Double.NaN
        return dot / (sqrt(na) * sqrt(nb))
    }
}

// 固定大小的「前几名」：只留得分最高的 capacity 个，不管一共扫了多少条，内存都不变。
// 得分一样时编号大的（更新的）留下
class TopK(private val capacity: Int) {
    private val heap = PriorityQueue<Scored>(compareBy<Scored>({ it.score }, { it.id }))

    fun offer(id: Long, score: Double) {
        if (capacity <= 0 || score.isNaN()) return
        val item = Scored(id, score)
        if (heap.size < capacity) {
            heap.add(item)
            return
        }
        val worst = heap.peek() ?: return
        if (score > worst.score || (score == worst.score && id > worst.id)) {
            heap.poll()
            heap.add(item)
        }
    }

    fun sortedDescending(): List<Scored> =
        heap.sortedWith(compareByDescending<Scored> { it.score }.thenByDescending { it.id })
}
