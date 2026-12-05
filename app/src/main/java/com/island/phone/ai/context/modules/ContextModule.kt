package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest

// 一次读取过程里所有模块共用的东西：资料入口和「读取时间」
class ContextEnv(val data: ContextData, val now: Long)

// 每种资料一个读取模块。模块只管读出自己那一类的块，是否适用、开关有没有打开由 ContextReader 先判断。
// 读不到就返回写明原因的跳过块，不抛错、不返回空标题的块
interface ContextModule {
    val kind: ContextBlockKind

    suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock>
}
