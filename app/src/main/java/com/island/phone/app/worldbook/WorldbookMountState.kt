package com.island.phone.app.worldbook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.data.worldbook.WorldbookRepository
import com.island.phone.data.worldbook.WorldbookSceneRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 挂载页的状态：只管「这个场景 + 这个对象」下面挂了哪些世界书，不分位置（位置是条目自己的设置）。
// 场景和对象由打开页面的地方（每个 App 里角色的设置页）决定，页面里不能换
class WorldbookMountState(
    val scene: String,
    val ownerType: Int,
    val ownerId: Long,
    private val mounts: WorldbookMountRepository,
    private val books: WorldbookRepository,
    private val scope: CoroutineScope,
) {
    private val slot: Int = WorldbookSceneRules.MOUNT_SLOT

    var allBooks by mutableStateOf<List<WorldbookEntity>>(emptyList())
        private set
    var mounted by mutableStateOf<List<WorldbookMountEntity>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set

    var toastText by mutableStateOf("")
        private set
    var toastOn by mutableStateOf(false)

    fun say(text: String) {
        toastText = text
        toastOn = true
    }

    fun reload() {
        scope.launch { load() }
    }

    private suspend fun load() {
        allBooks = books.books()
        mounted = mounts.mounts(scene, ownerType, ownerId, slot)
        loaded = true
    }

    fun bookName(bookId: Long): String = allBooks.firstOrNull { it.id == bookId }?.name.orEmpty()

    // 还没挂的世界书
    fun candidates(): List<WorldbookEntity> {
        val taken = mounted.map { it.worldbookId }.toSet()
        return allBooks.filter { it.id !in taken }
    }

    fun add(bookId: Long) {
        scope.launch {
            val ok = mounts.add(scene, ownerType, ownerId, slot, bookId)
            if (!ok) say("没挂上")
            load()
        }
    }

    fun toggle(mount: WorldbookMountEntity, enabled: Boolean) {
        scope.launch {
            mounts.setEnabled(mount, enabled)
            load()
        }
    }

    fun remove(mountId: Long) {
        scope.launch {
            mounts.remove(mountId)
            load()
        }
    }

    fun move(mountId: Long, newIndex: Int) {
        scope.launch {
            mounts.move(scene, ownerType, ownerId, slot, mountId, newIndex)
            load()
        }
    }
}
