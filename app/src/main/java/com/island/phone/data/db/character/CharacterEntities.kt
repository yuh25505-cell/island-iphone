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
    // 关系设定里的整体说明（角色和各人之间的具体关系在关系表里）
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

// NPC 绑定的角色：一个 NPC 可以绑定一个或多个角色，也可以一个都不绑；同一个 NPC 和同一个角色只有一条
@Entity(
    tableName = "npc_bindings",
    primaryKeys = ["npcId", "roleId"],
    indices = [Index(value = ["roleId"])],
)
data class NpcBindingEntity(
    val npcId: Long,
    val roleId: Long,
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

// 关系设定里的一条关系：两个人之间是什么关系，一对人只存一条（不分先后）。
// 每一端是一个「点」：kind 为 0 是角色或 NPC（characters 表），1 是我的人设（user_personas 表）。
// 存的时候固定把「小的点」放在 a 端，所以同一对人不会存成两条。
@Entity(
    tableName = "character_relations",
    indices = [
        Index(value = ["aKind", "aId", "bKind", "bId"], unique = true),
        Index(value = ["bKind", "bId"]),
    ],
)
data class RelationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val aKind: Int,
    val aId: Long,
    val bKind: Int,
    val bId: Long,
    val label: String,
    val createdAt: Long,
    val updatedAt: Long,
)

object RelationKind {
    const val CHARACTER = 0
    const val PERSONA = 1
}
