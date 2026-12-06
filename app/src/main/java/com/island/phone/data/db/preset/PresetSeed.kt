package com.island.phone.data.db.preset

// 写入预设时用的一个条目，history 是它的历史正文（从旧到新）
data class PresetItemSeed(
    val item: PresetItemEntity,
    val history: List<String> = emptyList(),
)

// 写入预设时用的一套预设和它的全部条目
data class PresetSeed(
    val profile: PresetProfileEntity,
    val items: List<PresetItemSeed>,
)
