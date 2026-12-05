package com.island.phone.app.chat.contacts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.character.CharacterRepository
import com.island.phone.data.db.character.CharacterEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 联系人列表的状态：角色、NPC 各分页读（每页 50），搜索按名字过滤，删除走登记处
class ContactsState(
    private val repo: CharacterRepository,
    private val scope: CoroutineScope,
) {
    var roles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var npcs by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var roleTotal by mutableIntStateOf(0)
        private set
    var npcTotal by mutableIntStateOf(0)
        private set
    var results by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var keyword by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)
        private set

    // 正要删除的角色；弹窗关闭动画里要用名字，所以名字单独留一份
    var pendingDelete by mutableStateOf<CharacterEntity?>(null)
        private set
    var deleteName by mutableStateOf("")
        private set

    fun reload() {
        scope.launch {
            roles = repo.page(isNpc = false, offset = 0, limit = maxOf(CharacterRepository.PAGE_SIZE, roles.size))
            npcs = repo.page(isNpc = true, offset = 0, limit = maxOf(CharacterRepository.PAGE_SIZE, npcs.size))
            roleTotal = repo.count(isNpc = false)
            npcTotal = repo.count(isNpc = true)
            if (keyword.isNotBlank()) results = repo.search(keyword)
            loaded = true
        }
    }

    fun loadMore(isNpc: Boolean) {
        scope.launch {
            if (isNpc) {
                npcs = npcs + repo.page(isNpc = true, offset = npcs.size)
            } else {
                roles = roles + repo.page(isNpc = false, offset = roles.size)
            }
        }
    }

    // 搜索框里的字变了。名字不能叫 setKeyword，会和上面 keyword 自带的写入方法撞名
    fun updateKeyword(value: String) {
        keyword = value
        scope.launch {
            val found = if (value.isBlank()) emptyList() else repo.search(value)
            if (keyword == value) results = found
        }
    }

    fun askDelete(character: CharacterEntity) {
        deleteName = character.name
        pendingDelete = character
    }

    fun cancelDelete() {
        pendingDelete = null
    }

    fun confirmDelete() {
        val target = pendingDelete ?: return
        pendingDelete = null
        scope.launch {
            runCatching { repo.delete(target.id) }
            ChatRevision.bumpCharacters()
        }
    }
}
