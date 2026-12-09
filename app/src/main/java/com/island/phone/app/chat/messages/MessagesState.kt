package com.island.phone.app.chat.messages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.repo.ConversationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 「消息」标签的状态：置顶的会话（宫格）、其余会话（列表）、发起私聊的选角色、删除确认、提示条
class MessagesState(
    private val repo: ConversationRepository,
    private val scope: CoroutineScope,
) {
    var pinned by mutableStateOf<List<ConversationRow>>(emptyList())
        private set
    var others by mutableStateOf<List<ConversationRow>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set

    // 发起私聊：有人可选时弹出选角色的居中弹窗
    var pickRoles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var pickVisible by mutableStateOf(false)
        private set

    // 正要删除的会话；弹窗关闭动画里要用名字，所以名字单独留一份
    var pendingDelete by mutableStateOf<ConversationRow?>(null)
        private set
    var deleteName by mutableStateOf("")
        private set

    // 置顶宫格里长按一个头像出的选项弹窗
    var pinnedAction by mutableStateOf<ConversationRow?>(null)
        private set
    var actionName by mutableStateOf("")
        private set

    // 提示条的文字，空字符串就是不显示
    var toast by mutableStateOf("")
        private set
    var toastVisible by mutableStateOf(false)
        private set

    fun reload() {
        scope.launch {
            val all = repo.rows()
            pinned = all.filter { it.conversation.pinned }.sortedByDescending { it.conversation.pinnedAt }
            others = all.filter { !it.conversation.pinned }
            loaded = true
        }
    }

    // 点「＋」或空列表里的「发起聊天」：
    // 一个角色都没有就去新建角色；角色都已经有会话了就提示；否则弹出选角色
    fun startChat(onNoRole: () -> Unit, allHaveText: String) {
        scope.launch {
            if (!repo.hasAnyRole()) {
                onNoRole()
                return@launch
            }
            val roles = repo.availableRoles()
            if (roles.isEmpty()) {
                showToast(allHaveText)
            } else {
                pickRoles = roles
                pickVisible = true
            }
        }
    }

    fun closePick() {
        pickVisible = false
    }

    // 选了一个角色：建好会话（已有就直接用），列表里出现这一行
    fun pick(character: CharacterEntity) {
        pickVisible = false
        scope.launch {
            runCatching { repo.openPrivate(character.id) }
            ChatRevision.bumpConversations()
        }
    }

    fun togglePin(row: ConversationRow, fullText: String) {
        val target = !row.conversation.pinned
        scope.launch {
            val ok = runCatching { repo.setPinned(row.conversation.id, target) }.getOrDefault(false)
            if (!ok) showToast(fullText)
            ChatRevision.bumpConversations()
        }
    }

    fun askDelete(row: ConversationRow, name: String) {
        deleteName = name
        pendingDelete = row
    }

    fun cancelDelete() {
        pendingDelete = null
    }

    fun confirmDelete(alsoMemory: Boolean) {
        val target = pendingDelete ?: return
        pendingDelete = null
        scope.launch {
            runCatching { repo.delete(target.conversation.id, alsoMemory) }
            ChatRevision.bumpConversations()
        }
    }

    fun openPinnedAction(row: ConversationRow, name: String) {
        actionName = name
        pinnedAction = row
    }

    fun closePinnedAction() {
        pinnedAction = null
    }

    fun dismissToast() {
        toastVisible = false
    }

    private fun showToast(text: String) {
        toast = text
        toastVisible = true
    }
}
