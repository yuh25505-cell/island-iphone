package com.island.phone.data.db.memory

// 记忆表里用到的固定取值。数据库里存数字，代码里用这些名字，不要到处写死数字。

// 记忆归属范围
object MemoryOwnerScope {
    const val CHARACTER = 0
    const val USER = 1
    const val GROUP = 2
    const val RELATION = 3
    const val TIMELINE = 4
}

// 可见范围
object MemoryVisibility {
    const val PRIVATE = 0
    const val SHARED = 1
    const val APP_SCOPED = 2
}

// 时间精度
object TimePrecision {
    const val UNKNOWN = 0
    const val YEAR = 1
    const val MONTH = 2
    const val DAY = 3
    const val MINUTE = 4
    const val SECOND = 5
}

// 记忆类型
object MemoryType {
    const val EVENT = 0
    const val SEMANTIC = 1
    const val COMMITMENT = 2
    const val MILESTONE = 3
    const val PREFERENCE = 4
    const val STATE = 5
}

// 记忆状态
object MemoryStatus {
    const val ACTIVE = 0
    const val SUPERSEDED = 1
    const val DISPUTED = 2
    const val ARCHIVED = 3
    const val DELETED = 4

    // 待确认：模型没把握、写了不确定的地方，或可信度是猜的。不当作确定事实注入（0.1.218 新增，只是新取值，表结构没变）
    const val PENDING = 5
}

// 记忆之间的关系
object MemoryLinkType {
    const val SAME_EVENT = 0
    const val FOLLOW_UP = 1
    const val SAME_PERSON = 2
    const val FULFILLS = 3
}

// 来源角色
object MemorySourceRole {
    const val ORIGINAL = 0
    const val SUPPLEMENT = 1
}

// 后台任务类型
object MemoryTaskType {
    const val SUMMARIZE = 0
    const val EMBED = 1
    const val RERANK = 2
}

// 后台任务状态
object MemoryTaskStatus {
    const val PENDING = 0
    const val RUNNING = 1
    const val DONE = 2
    const val FAILED = 3
}

// 记忆的旧版本是因为什么存下来的
object MemoryVersionReason {
    const val EDIT = 0
    const val MERGE = 1
    const val SPLIT = 2

    // 后台写入时自动改动的：被新状态取代、被标成有争议（0.1.222 新增，只是新取值，表结构没变）
    const val AUTO_UPDATE = 3
}
