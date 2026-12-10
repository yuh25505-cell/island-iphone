package com.island.phone.data.db.sticker

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 表情包分组（P9-1d）。名字不重复
@Entity(tableName = "sticker_groups", indices = [Index(value = ["name"], unique = true)])
data class StickerGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int,
    val createdAt: Long,
)

// 一个表情包。groupId 为 0 表示没分组；name 全库不重复（模型靠名字挑图）；
// fileName 只记文件名，文件放在软件图片文件夹的 stickers 里；description 是画面内容；
// sourceKey 是导入时的网址或图片指纹，用来避免重复导入
@Entity(
    tableName = "stickers",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["groupId"]),
        Index(value = ["sourceKey"]),
    ],
)
data class StickerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val name: String,
    val fileName: String,
    val description: String,
    val sourceKey: String,
    val createdAt: Long,
    val lastUsedAt: Long,
)
