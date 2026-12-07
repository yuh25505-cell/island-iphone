package com.island.phone.app.worldbook

import android.content.Context
import android.net.Uri
import com.island.phone.data.worldbook.WorldbookTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 把一本世界书写到用户选好的文件里；成功返回真
suspend fun writeWorldbookExport(context: Context, transfer: WorldbookTransfer, uri: Uri, bookId: Long): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val out = context.contentResolver.openOutputStream(uri) ?: error("cannot open")
            out.use { transfer.export(bookId, it) }
        }.getOrDefault(false)
    }
