package com.island.phone.data.db.preset

// 预设、世界书挂载、发送快照表里用到的固定取值。数据库里存数字或固定文字，代码里用这些名字，不要到处写死。

// 预设所属的场景。场景是文字，以后新增 App 的预设直接加一个名字，不用改表
object PresetScene {
    const val CHAT = "chat"
    const val MEET = "meet"
    const val DREAM = "dream"
    const val MEMORY_SUMMARY = "memory_summary"
}

// 条目内容从哪来：固定正文 / 动态读取 / 世界书槽位 / 变量 / 任务模板
object PresetItemSource {
    const val FIXED_TEXT = 0
    const val DYNAMIC_READ = 1
    const val WORLDBOOK_SLOT = 2
    const val VARIABLE = 3
    const val TASK_TEMPLATE = 4
}

// 条目类型标签，只是帮助用户理解的颜色小标，不影响排序。
// GENERAL 是预设自己写完整内容的通用条目（比如「岛屿机世界设定」）
object PresetItemTag {
    const val READ = 0
    const val WORLDBOOK = 1
    const val TASK = 2
    const val CUSTOM = 3
    const val GENERAL = 4
}

// 世界书挂载的四个位置
object PresetWorldbookSlot {
    const val HIGHEST = 0
    const val BEFORE = 1
    const val MIDDLE = 2
    const val AFTER = 3
}

// 世界书挂载属于谁：整个场景通用 / 指定角色 / 指定群聊 / 指定我的人设。属于场景通用时 ownerId 固定写 0。
// 数字存进数据库，不能改顺序，以后只能往后加
object MountOwner {
    const val SCENE = 0
    const val CHARACTER = 1
    const val GROUP = 2
    const val USER_PERSONA = 3
}

object PresetLimits {
    // 条目排序值之间的间隔。拖动时只改被拖的那一条，间隔用完了才整体重新编号
    const val SORT_GAP = 1000L

    // 每个条目保留最近几个历史正文
    const val KEEP_VERSIONS = 5

    // 发送快照只留最近一批
    const val SNAPSHOT_KEEP = 20
}
