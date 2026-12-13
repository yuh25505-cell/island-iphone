package com.island.phone.app.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.app.home.HomeAppIcon
import com.island.phone.app.home.HomeAppItem
import com.island.phone.app.home.HomeFirstPageLayout
import com.island.phone.app.home.HomeSecondPageLayout
import com.island.phone.app.home.HomeThirdPageLayout
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.files.HomeWidgetImages
import com.island.phone.data.settings.AppearanceStore
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch

@Composable
fun IconsScreen(onBack: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val store = remember { AppearanceStore(context) }
    val scope = rememberCoroutineScope()
    val icons = LocalAppearance.current.icons
    val apps = remember {
        (
            HomeFirstPageLayout.items.filterIsInstance<HomeAppItem>() +
                HomeFirstPageLayout.dock +
                HomeSecondPageLayout.items.filterIsInstance<HomeAppItem>() +
                HomeThirdPageLayout.items.filterIsInstance<HomeAppItem>()
            ).distinctBy { it.iconName }
    }
    var target by remember { mutableStateOf<HomeAppItem?>(null) }
    var pickFor by remember { mutableStateOf<String?>(null) }
    var resetAll by remember { mutableStateOf(false) }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val name = pickFor
        pickFor = null
        if (uri != null && name != null) {
            scope.launch {
                val path = HomeWidgetImages.importPicked(context, uri)
                if (path == null) {
                    toastText = "图片读取失败"
                    toastOn = true
                } else {
                    val saved = HomeWidgetImages.commit(context, listOf(path), listOfNotNull(icons[name]))
                    store.setIcon(name, saved.firstOrNull().orEmpty())
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "图标", largeTitle = false, backText = "外观", onBack = onBack) {
            SettingsGroup {
                apps.forEachIndexed { index, app ->
                    AppearanceRow(
                        title = app.label,
                        divider = index < apps.lastIndex,
                        onClick = { target = app },
                        leading = { HomeAppIcon(name = app.iconName, size = 40.dp, enabled = false) },
                    )
                }
            }
            if (icons.isNotEmpty()) {
                SettingsGap()
                SettingsGroup {
                    AppearanceCenterRow(title = "全部恢复默认图标", color = colors.red, onClick = { resetAll = true })
                }
            }
        }

        val t = target
        IosActionSheet(
            visible = t != null,
            actions = if (t == null) {
                emptyList()
            } else {
                buildList {
                    add(
                        SheetAction(title = "从相册选择") {
                            target = null
                            pickFor = t.iconName
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    )
                    if (icons.containsKey(t.iconName)) {
                        add(
                            SheetAction(title = "恢复默认图标", destructive = true) {
                                target = null
                                scope.launch {
                                    HomeWidgetImages.commit(context, emptyList(), listOfNotNull(icons[t.iconName]))
                                    store.setIcon(t.iconName, "")
                                }
                            },
                        )
                    }
                }
            },
            cancelText = "取消",
            onDismiss = { target = null },
        )

        IosActionSheet(
            visible = resetAll,
            actions = listOf(
                SheetAction(title = "全部恢复默认图标", destructive = true) {
                    resetAll = false
                    scope.launch {
                        HomeWidgetImages.commit(context, emptyList(), icons.values.toList())
                        store.clearIcons()
                    }
                },
            ),
            cancelText = "取消",
            onDismiss = { resetAll = false },
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}
