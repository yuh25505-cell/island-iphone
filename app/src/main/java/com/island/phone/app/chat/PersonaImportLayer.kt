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

// 一次导入的请求：current 是人设编辑弹窗里此刻的文字，apply 把导入的结果写回弹窗里
class PersonaImportRequest(
    val current: String,
    val apply: (String) -> Unit,
)

// 从 txt / docx 文件导入人设正文，整个文件原样导入，不限制大小。
// 入口是人设编辑弹窗里的「从文件导入」按钮：点了就把一个 request 传进来，这里看到就打开文件选择，打开后调 onStarted 让调用方把 request 清空。
// 弹窗里现在是空的就直接填进去；已经有字时弹出居中选项，让你选「覆盖」或「接在后面」。
// 这个组件要放在人设编辑弹窗的后面，覆盖选项才会显示在弹窗上面。
@Composable
fun PersonaImportLayer(
    request: PersonaImportRequest?,
    onStarted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf<PersonaImportRequest?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var toastText by remember { mutableStateOf("") }
    var toastVisible by remember { mutableStateOf(false) }
    val unsupported = stringResource(R.string.chat_import_unsupported)
    val failed = stringResource(R.string.chat_import_failed)
    val empty = stringResource(R.string.chat_import_empty)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val req = active
        if (uri == null || req == null) {
            active = null
        } else {
            scope.launch {
                val message: String? = when (val result = PersonaTextImporter.read(context, uri)) {
                    is ImportResult.Text -> {
                        if (req.current.isBlank()) {
                            req.apply(result.text)
                            active = null
                        } else {
                            pending = result.text
                        }
                        null
                    }
                    ImportResult.Unsupported -> unsupported
                    ImportResult.Empty -> empty
                    ImportResult.Failed -> failed
                }
                if (message != null) {
                    active = null
                    toastText = message
                    toastVisible = true
                }
            }
        }
    }
    LaunchedEffect(request) {
        if (request != null) {
            active = request
            onStarted()
            picker.launch(arrayOf("*/*"))
        }
    }

    IosChoiceDialog(
        visible = pending != null,
        title = stringResource(R.string.chat_import_title),
        items = listOf(
            ChoiceItem(stringResource(R.string.chat_import_replace)) {
                val text = pending
                val req = active
                pending = null
                active = null
                if (text != null && req != null) req.apply(text)
            },
            ChoiceItem(stringResource(R.string.chat_import_append)) {
                val text = pending
                val req = active
                pending = null
                active = null
                if (text != null && req != null) req.apply(req.current.trimEnd() + "\n\n" + text)
            },
        ),
        cancelText = stringResource(R.string.chat_cancel),
        onDismiss = {
            pending = null
            active = null
        },
    )
    IosToast(visible = toastVisible, text = toastText, onDismiss = { toastVisible = false })
}
