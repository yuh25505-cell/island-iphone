package com.island.phone.data.db.worldbook

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 世界书：一本书下面有分类和条目。
// category 是整本书所属的分类名，空字符串表示没分类。
// 世界书挂到哪个场景、哪个角色，不在这里存，在 worldbook_mounts（data/db/preset/）里存。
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

// 世界书里的分类。排序值用间隔很大的整数，拖动时只改被拖的那一个
@Entity(
    tableName = "worldbook_categories",
    indices = [Index(value = ["worldbookId", "sortOrder"])],
)
data class WorldbookCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val worldbookId: Long,
    val name: String,
    val sortOrder: Long,
)

// 世界书里的一个条目。
// categoryId 为空表示没分类（排在所有分类的后面）。
// scope 见 WorldbookScope：全局、指定角色、指定群聊；指定角色或群聊时，bindIds 是编号列表（文字形式的数组，比如 [1,12]）。
// triggerMode 见 WorldbookTrigger：常驻、关键词；关键词触发时 keywords 是关键词列表（文字形式的数组）。
// sortOrder 只在同一个分类里比大小，是列表里拖动排的位置。
// injectOrder 是注入数字：读取时数字越大越先读，越小越后读，一样大的按列表里的顺序。默认 100
@Entity(
    tableName = "worldbook_entries",
    indices = [
        Index(value = ["worldbookId", "sortOrder"]),
        Index(value = ["categoryId"]),
    ],
)
data class WorldbookEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val worldbookId: Long,
    val categoryId: Long? = null,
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

// 只查编号和排序值，拖动时用，不把正文读出来
data class WorldbookOrder(
    val id: Long,
    val sortOrder: Long,
)
