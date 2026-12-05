package com.island.phone.data.character

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterDao
import com.island.phone.data.db.character.CharacterEntity
import java.io.File

// 保存结果。名字为空、名字重名时界面把名字框变红并拦住保存
sealed interface SaveResult {
    data class Saved(val id: Long) : SaveResult
    data object NameEmpty : SaveResult
    data object NameTaken : SaveResult
    data object NotFound : SaveResult
}

// 角色编辑页填的内容
data class CharacterDraft(
    val name: String,
    val avatarPath: String? = null,
    val persona: String = "",
    val isNpc: Boolean = false,
    // NPC 绑定的角色编号（可多个，从小到大排好）；没绑定或不是 NPC 时为空
    val roleIds: List<Long> = emptyList(),
)

// 角色和 NPC 的读写入口。只管存取，不拼提示词。
class CharacterRepository(
    private val db: IslandDatabase,
    val registry: CharacterDeleteRegistry,
    private val avatarDeleter: (String) -> Unit = { path -> runCatching { File(path).delete() } },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.characterDao()

    suspend fun create(draft: CharacterDraft): SaveResult {
        val name = draft.name.trim()
        if (name.isEmpty()) return SaveResult.NameEmpty
        val now = clock()
        val id = dao.createUnique(
            CharacterEntity(
                name = name,
                avatarPath = draft.avatarPath,
                persona = draft.persona,
                isNpc = draft.isNpc,
                createdAt = now,
                updatedAt = now,
            ),
            draft.roleIds,
        )
        return if (id == CharacterDao.NAME_TAKEN) SaveResult.NameTaken else SaveResult.Saved(id)
    }

    suspend fun update(id: Long, draft: CharacterDraft): SaveResult {
        val name = draft.name.trim()
        if (name.isEmpty()) return SaveResult.NameEmpty
        val oldAvatar = dao.byId(id)?.avatarPath
        val code = dao.updateCard(
            id = id,
            name = name,
            avatarPath = draft.avatarPath,
            persona = draft.persona,
            isNpc = draft.isNpc,
            roleIds = draft.roleIds,
            now = clock(),
        )
        return when (code) {
            CharacterDao.UPDATE_OK -> {
                // 换了头像，旧头像文件不再有用
                if (oldAvatar != null && oldAvatar != draft.avatarPath) avatarDeleter(oldAvatar)
                SaveResult.Saved(id)
            }
            CharacterDao.UPDATE_NAME_TAKEN -> SaveResult.NameTaken
            else -> SaveResult.NotFound
        }
    }

    suspend fun get(id: Long): CharacterEntity? = dao.byId(id)

    suspend fun all(): List<CharacterEntity> = dao.all()

    // 联系人列表分页：isNpc 为 false 是角色，true 是 NPC，每页默认 50
    suspend fun page(isNpc: Boolean, offset: Int, limit: Int = PAGE_SIZE): List<CharacterEntity> =
        dao.page(isNpc, limit, offset)

    suspend fun count(isNpc: Boolean): Int = dao.countByKind(isNpc)

    // 全部角色（不含 NPC），选「NPC 绑定哪些角色」时用
    suspend fun roles(): List<CharacterEntity> = dao.allRoles()

    // 这个 NPC 绑定的角色编号，从小到大
    suspend fun boundRoleIds(npcId: Long): List<Long> = dao.roleIdsOf(npcId)

    // 这个 NPC 绑定的角色，按名字排
    suspend fun boundRoles(npcId: Long): List<CharacterEntity> = dao.rolesOf(npcId)

    suspend fun search(keyword: String, limit: Int = 100): List<CharacterEntity> =
        dao.searchByName(keyword.trim(), limit)

    // 名字有没有被占用（包括我的人设）。编辑时 exceptId 传这个角色自己的 ID，新建传 0
    suspend fun nameTaken(name: String, exceptId: Long = 0): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && dao.nameTaken(trimmed, exceptId)
    }

    // 手动改人生阶段摘要时 editedByUser 传 true，之后自动整理不能直接覆盖
    suspend fun setLifeStageSummary(id: Long, summary: String, editedByUser: Boolean) {
        dao.setLifeStage(id, summary, editedByUser, clock())
    }

    // 删除确认弹窗里「会一起删掉什么」的清单
    fun deletePreview(): List<String> = registry.descriptions()

    // 删除角色：登记过的清理和角色本身在同一个事务里删，失败整体回滚。头像文件在成功之后再删
    suspend fun delete(id: Long): Boolean {
        val old = dao.byId(id) ?: return false
        db.withTransaction {
            registry.cleanAll(id)
            dao.deleteRow(id)
        }
        old.avatarPath?.let(avatarDeleter)
        return true
    }

    companion object {
        const val PAGE_SIZE = 50
    }
}
