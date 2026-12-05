package com.island.phone.app.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.island.phone.R
import com.island.phone.data.files.ImportResult
import com.island.phone.data.files.PersonaTextImporter
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.launch

// 从 txt / docx 文件导入人设正文。页面里的「从文件导入」一行每点一次就把 trigger 加一，这里看到数字变了就打开文件选择。
// 现在人设框是空的就直接填进去；已经有字时弹出居中选项，让你选「覆盖」或「接在后面」。
@Composable
fun PersonaImportLayer(
    trigger: Int,
    current: String,
    maxLength: Int,
    onApply: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<String?>(null) }
    var toastText by remember { mutableStateOf("") }
    var toastVisible by remember { mutableStateOf(false) }
    val unsupported = stringResource(R.string.chat_import_unsupported)
    val failed = stringResource(R.string.chat_import_failed)
    val empty = stringResource(R.string.chat_import_empty)
    val truncated = stringResource(R.string.chat_import_truncated)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val message: String? = when (val result = PersonaTextImporter.read(context, uri)) {
                    is ImportResult.Text -> {
                        val text = result.text.take(maxLength)
                        if (current.isBlank()) onApply(text) else pending = text
                        if (result.text.length > maxLength) truncated else null
                    }
                    ImportResult.Unsupported -> unsupported
                    ImportResult.Empty -> empty
                    ImportResult.Failed -> failed
                }
                if (message != null) {
                    toastText = message
                    toastVisible = true
                }
            }
        }
    }
    LaunchedEffect(trigger) {
        if (trigger > 0) picker.launch(arrayOf("*/*"))
    }

    IosChoiceDialog(
        visible = pending != null,
        title = stringResource(R.string.chat_import_title),
        items = listOf(
            ChoiceItem(stringResource(R.string.chat_import_replace)) {
                val text = pending
                pending = null
                if (text != null) onApply(text)
            },
            ChoiceItem(stringResource(R.string.chat_import_append)) {
                val text = pending
                pending = null
                if (text != null) onApply((current.trimEnd() + "\n\n" + text).take(maxLength))
            },
        ),
        cancelText = stringResource(R.string.chat_cancel),
        onDismiss = { pending = null },
    )
    IosToast(visible = toastVisible, text = toastText, onDismiss = { toastVisible = false })
}
