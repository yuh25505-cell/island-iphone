package com.island.phone.data.character

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.PersonaDao
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.preset.MountOwner
import java.io.File

// 我的人设编辑页填的内容
data class PersonaDraft(
    val name: String,
    val avatarPath: String? = null,
    val body: String = "",
)

enum class PersonaDeleteResult { DELETED, LAST_ONE, NOT_FOUND }

// 我的人设的读写入口。只管存取，不拼提示词。
class PersonaRepository(
    private val db: IslandDatabase,
    private val avatarDeleter: (String) -> Unit = { path -> runCatching { File(path).delete() } },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.personaDao()

    suspend fun create(draft: PersonaDraft): SaveResult {
        val name = draft.name.trim()
        if (name.isEmpty()) return SaveResult.NameEmpty
        val now = clock()
        val id = dao.createUnique(
            PersonaEntity(
                name = name,
                avatarPath = draft.avatarPath,
                body = draft.body,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return if (id == PersonaDao.NAME_TAKEN) SaveResult.NameTaken else SaveResult.Saved(id)
    }

    suspend fun update(id: Long, draft: PersonaDraft): SaveResult {
        val name = draft.name.trim()
        if (name.isEmpty()) return SaveResult.NameEmpty
        val oldAvatar = dao.byId(id)?.avatarPath
        return when (dao.updateCard(id, name, draft.avatarPath, draft.body, clock())) {
            PersonaDao.UPDATE_OK -> {
                if (oldAvatar != null && oldAvatar != draft.avatarPath) avatarDeleter(oldAvatar)
                SaveResult.Saved(id)
            }
            PersonaDao.UPDATE_NAME_TAKEN -> SaveResult.NameTaken
            else -> SaveResult.NotFound
        }
    }

    suspend fun get(id: Long): PersonaEntity? = dao.byId(id)

    // 正在使用的在最前面，其余按最近修改排
    suspend fun all(): List<PersonaEntity> = dao.all()

    suspend fun current(): PersonaEntity? = dao.current()

    suspend fun count(): Int = dao.count()

    suspend fun setCurrent(id: Long): Boolean = dao.setCurrent(id)

    suspend fun nameTaken(name: String, exceptId: Long = 0): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && dao.nameTaken(trimmed, exceptId)
    }

    // 只剩一个时不删；删掉正在使用的，自动改用最近修改的另一个；删掉后，这个人设在各个场景里的世界书挂载也一起清掉
    suspend fun delete(id: Long): PersonaDeleteResult {
        val old = dao.byId(id)
        val result = when (dao.deleteSafely(id)) {
            PersonaDao.DELETE_OK -> PersonaDeleteResult.DELETED
            PersonaDao.DELETE_LAST_ONE -> PersonaDeleteResult.LAST_ONE
            else -> PersonaDeleteResult.NOT_FOUND
        }
        if (result == PersonaDeleteResult.DELETED) {
            db.presetDao().deleteMountsOfOwner(MountOwner.USER_PERSONA, id)
            old?.avatarPath?.let(avatarDeleter)
        }
        return result
    }
}
