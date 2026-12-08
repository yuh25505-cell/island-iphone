package com.island.phone.data.db.preset

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 每个场景的一套预设。同一个场景可以有多套，同一时间只有一套「使用中」
@Entity(
    tableName = "preset_profiles",
    indices = [Index(value = ["scene"])],
)
data class PresetProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scene: String,
    val name: String,
    val official: Boolean = false,
    val inUse: Boolean = false,
    val version: Int = 1,
    val createdAt: Long,
    val updatedAt: Long,
)

// 预设里的一个条目。排序值越小越靠前，拖动就是改它。
// stableCode 是稳定编号（A3、B1 这类），用户自己新增的用 custom_ 开头；taskLimit 是限定任务的列表（文字数组），空数组表示所有任务都用
@Entity(
    tableName = "preset_items",
    indices = [
        Index(value = ["presetId", "sortOrder"]),
        Index(value = ["presetId", "stableCode"], unique = true),
    ],
)
data class PresetItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val presetId: Long,
    val stableCode: String,
    val displayName: String,
    val promptTitle: String,
    val contentSource: Int,
    val body: String = "",
    val defaultBody: String = "",
    val enabled: Boolean = true,
    val sortOrder: Long,
    val itemTag: Int,
    val taskLimit: String = "[]",
    val version: Int = 1,
    val deletable: Boolean = true,
)

// 世界书挂载：挂在「哪个场景、哪个角色（或群聊）、哪个位置、哪本书」，和预设没有关系。
// 预设里只有四个位置条目（最高、前、中、后），管这些位置排在提示词的哪里；挂哪些书由这里管。
// 不同角色挂不同的书，却可以共用同一套预设。ownerType 见 MountOwner：0 是这个场景里所有角色通用，1 是指定角色，2 是指定群聊。
@Entity(
    tableName = "worldbook_mounts",
    indices = [
        Index(value = ["scene", "ownerType", "ownerId", "slot", "worldbookId"], unique = true),
        Index(value = ["worldbookId"]),
    ],
)
data class WorldbookMountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scene: String,
    val ownerType: Int = MountOwner.SCENE,
    val ownerId: Long = 0,
    val slot: Int,
    val worldbookId: Long,
    val enabled: Boolean = true,
    val sortNo: Int = 0,
)

// 开发调试用的发送快照：这一次实际注入了哪些条目、什么顺序、最终文本。只在开发者开关打开时写
@Entity(
    tableName = "prompt_snapshots",
    indices = [
        Index(value = ["requestId"]),
        Index(value = ["createdAt"]),
    ],
)
data class PromptSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val requestId: String,
    val scene: String,
    val presetId: Long,
    val itemOrder: String = "[]",
    val finalText: String,
    val receiptRequestId: String? = null,
    val createdAt: Long,
)

// 只查条目编号和排序值，拖动时用，不把正文读出来
data class PresetItemOrder(
    val id: Long,
    val sortOrder: Long,
)
