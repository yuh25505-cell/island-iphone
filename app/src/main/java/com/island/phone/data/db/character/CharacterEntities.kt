package com.island.phone.data.db.character

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 角色和 NPC 放在同一张表里，靠 isNpc 区分。每个角色的数据都按 id 分开存取。
// 头像图片存在应用文件区，这里只存路径。
@Entity(
    tableName = "characters",
    indices = [Index(value = ["name"]), Index(value = ["isNpc"])],
)
data class CharacterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val avatarPath: String? = null,
    // 人设正文
    val persona: String = "",
    // 口吻
    val tone: String = "",
    // 关系设定
    val relationship: String = "",
    val isNpc: Boolean = false,
    // 当前人生阶段摘要；用户手动改过就把 lifeStageEdited 记成 true，后面自动整理不能直接覆盖
    val lifeStageSummary: String = "",
    val lifeStageEdited: Boolean = false,
    // 每次编辑角色卡加一
    val cardVersion: Int = 1,
    val createdAt: Long,
    val updatedAt: Long,
)

// 我的人设，可以有多个，同一时间只有一个正在使用（isCurrent）
@Entity(
    tableName = "user_personas",
    indices = [Index(value = ["name"])],
)
data class PersonaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val avatarPath: String? = null,
    // 人设正文
    val body: String = "",
    val isCurrent: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)
