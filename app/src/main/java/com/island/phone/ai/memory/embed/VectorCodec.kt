package com.island.phone.ai.memory.embed

import java.nio.ByteBuffer
import java.nio.ByteOrder

// 向量在数据库里存成一串字节：每个数字占 4 个字节。纯计算，不碰数据库和界面。
object VectorCodec {

    fun encode(v: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { buf.putFloat(it) }
        return buf.array()
    }

    // 字节数不是 4 的倍数（数据坏了）当空向量
    fun decode(bytes: ByteArray): FloatArray {
        if (bytes.size % 4 != 0) return FloatArray(0)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }

    // 能用的向量：不是空的、没有缺的或坏的数字、不是全零。不合格的绝不写进数据库
    fun isUsable(v: FloatArray): Boolean =
        v.isNotEmpty() && v.all { it.isFinite() } && v.any { it != 0f }
}
