package com.island.phone.data.db.worldbook

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.island.phone.data.db.preset.PresetWorldbookSlot

// 世界书：一本书下面是一整列条目，条目没有分类。
// category 是整本书所属的分类名，空字符串表示没分类。
// 世界书挂到哪个场景、哪个角色，不在这里存，在 worldbook_mounts（data/db/preset/）里存；挂载只管「用哪几本书」，不管位置。
@Entity(
    tableName = "worldbooks",
    indices = [Index(value = ["name"])],
)
data class WorldbookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "''") val category: String = "",
)

// 世界书里的一个条目。
// scope 见 WorldbookScope：全局、指定角色、指定群聊；指定角色或群聊时，bindIds 是编号列表（文字形式的数组，比如 [1,12]）。
// triggerMode 见 WorldbookTrigger：常驻、关键词；关键词触发时 keywords 是关键词列表（文字形式的数组）。
// sortOrder 是整本书里拖动排的位置，只方便自己看。
// injectOrder 是注入数字：同一个位置里数字越大越先读，越小越后读，一样大的按列表里的顺序。默认 100。
// slot 是条目自己的位置（最高、前、中、后，见 PresetWorldbookSlot）：一个条目只有这一份位置、注入数字、范围、触发，挂到哪里都照这一份。默认「前」
@Entity(
    tableName = "worldbook_entries",
    indices = [
        Index(value = ["worldbookId", "sortOrder"]),
    ],
)
data class WorldbookEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val worldbookId: Long,
    val title: String,
    val body: String = "",
    val enabled: Boolean = true,
    val sortOrder: Long,
    val scope: Int = WorldbookScope.GLOBAL,
    val bindIds: String = "[]",
    val triggerMode: Int = WorldbookTrigger.ALWAYS,
    val keywords: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "100") val injectOrder: Int = WorldbookInject.DEFAULT,
    @ColumnInfo(defaultValue = "1") val slot: Int = WorldbookPosition.DEFAULT,
)

// 条目给谁看。数字存进数据库，不能改顺序，以后只能往后加
object WorldbookScope {
    const val GLOBAL = 0
    const val CHARACTER = 1
    const val GROUP = 2
}

// 条目什么时候出现。常驻是每次都在，关键词是本轮聊天里出现了关键词才在
object WorldbookTrigger {
    const val ALWAYS = 0
    const val KEYWORD = 1
}

// 注入数字的默认值和范围。数字越大越先读
object WorldbookInject {
    const val DEFAULT = 100
    const val MIN = 0
    const val MAX = 9999

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)
}

// 条目的位置：取值和 PresetWorldbookSlot 一样（0 最高、1 前、2 中、3 后）
object WorldbookPosition {
    const val DEFAULT = PresetWorldbookSlot.BEFORE

    fun valid(value: Int): Boolean = value in PresetWorldbookSlot.HIGHEST..PresetWorldbookSlot.AFTER

    fun clean(value: Int): Int = if (valid(value)) value else DEFAULT
}

// 只查编号和排序值，拖动时用，不把正文读出来
data class WorldbookOrder(
    val id: Long,
    val sortOrder: Long,
)
