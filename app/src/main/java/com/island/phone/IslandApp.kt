package com.island.phone

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.island.phone.app.appearance.AppearanceProvider
import com.island.phone.app.appearance.AppearanceScreen
import com.island.phone.app.appearance.FontsScreen
import com.island.phone.app.appearance.IconsScreen
import com.island.phone.app.appearance.LockWallpaperScreen
import com.island.phone.app.appearance.WallpaperScreen
import com.island.phone.app.boot.BootScreen
import com.island.phone.app.chat.ChatApp
import com.island.phone.app.chat.ChatShareLayer
import com.island.phone.app.chat.contacts.CharacterEditScreen
import com.island.phone.app.chat.contacts.ContactDetailScreen
import com.island.phone.app.chat.contacts.RelationsScreen
import com.island.phone.app.chat.conversation.ConversationScreen
import com.island.phone.app.chat.me.PersonaEditScreen
import com.island.phone.app.chat.me.PersonaListScreen
import com.island.phone.app.home.HomeScreen
import com.island.phone.app.lock.LockScreen
import com.island.phone.app.preset.PresetDetailScreen
import com.island.phone.app.preset.PresetHomeScreen
import com.island.phone.app.settings.AccountScreen
import com.island.phone.app.settings.SettingsScreen
import com.island.phone.app.settings.api.ApiKindScreen
import com.island.phone.app.settings.api.ApiListScreen
import com.island.phone.app.settings.api.ApiModelPickScreen
import com.island.phone.app.settings.api.ApiPresetEditScreen
import com.island.phone.app.settings.api.ApiPresetsScreen
import com.island.phone.app.settings.api.ImageGenScreen
import com.island.phone.app.settings.system.BackgroundActivityScreen
import com.island.phone.app.settings.system.BackupScreen
import com.island.phone.app.settings.system.DeveloperScreen
import com.island.phone.app.settings.system.ManualMemoryScreen
import com.island.phone.app.settings.system.RingtoneScreen
import com.island.phone.app.settings.system.SnapshotDetailScreen
import com.island.phone.app.settings.system.SnapshotListScreen
import com.island.phone.app.settings.system.StorageScreen
import com.island.phone.app.settings.system.SystemNotifyScreen
import com.island.phone.app.settings.system.SystemSettingsScreen
import com.island.phone.app.worldbook.WorldbookDetailScreen
import com.island.phone.app.worldbook.WorldbookHomeScreen
import com.island.phone.app.worldbook.WorldbookMountScreen
import com.island.phone.app.yunian.memory.MemoryDebugDetailScreen
import com.island.phone.app.yunian.memory.MemoryDebugScreen
import com.island.phone.app.yunian.memory.MemoryDetailScreen
import com.island.phone.app.yunian.memory.MemoryHomeScreen
import com.island.phone.app.yunian.memory.MemorySettingsScreen
import com.island.phone.app.yunian.memory.MemorySummaryDetailScreen
import com.island.phone.app.yunian.memory.MemorySummaryScreen
import com.island.phone.app.yunian.memory.MemoryVectorScreen
import com.island.phone.core.nav.IslandNavHost
import com.island.phone.core.nav.IslandNavigator
import com.island.phone.core.nav.Route
import com.island.phone.core.theme.ThemeMode
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.settings.ApiKind

@Composable
fun IslandApp(
    mode: ThemeMode,
    onModeChange: (ThemeMode) -> Unit,
    openChatId: Long = 0L,
    onChatOpened: () -> Unit = {},
    shareText: String = "",
    shareSubject: String = "",
    onShareHandled: () -> Unit = {},
) {
    val navigator = remember { IslandNavigator(Route.Home) }
    var booting by rememberSaveable { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(true) }
    // 导入桌面主题后加一，主屏幕按新数字重新建一次，就会读到刚导入的桌面
    var homeRev by remember { mutableStateOf(0) }
    // 屿年里有记忆被改过、删过、撤销过后加一，记忆总览按新数字重新读一遍
    var memoryRev by remember { mutableStateOf(0) }
    // 屿年里有总结被改过、恢复过、删过后加一，总结列表按新数字重新读一遍
    var summaryRev by remember { mutableStateOf(0) }
    // 点消息通知进来：跳过开机和锁屏，直接到那个人的聊天页
    LaunchedEffect(openChatId) {
        if (openChatId <= 0L) return@LaunchedEffect
        booting = false
        locked = false
        navigator.openConversation(openChatId)
        onChatOpened()
    }
    AppearanceProvider {
    Box(Modifier.fillMaxSize()) {
        IslandNavHost(navigator) { route ->
            when (route) {
                Route.Home -> key(homeRev) {
                    HomeScreen(
                        mode = mode,
                        onModeChange = onModeChange,
                        onOpenApp = { iconName ->
                            when (iconName) {
                                "Setup" -> navigator.push(Route.Settings)
                                "Style" -> navigator.push(Route.Appearance)
                                "Preset" -> navigator.push(Route.PresetHome)
                                "Chat" -> navigator.push(Route.Chat)
                                "Lore" -> navigator.push(Route.WorldbookHome)
                                "Year" -> navigator.push(Route.YunianMemory)
                            }
                        },
                    )
                }
                Route.Settings -> SettingsScreen(
                    mode = mode,
                    onModeChange = onModeChange,
                    onOpenAccount = { navigator.push(Route.Account) },
                    onOpenPresets = { navigator.push(Route.ApiPresets) },
                    onOpenKind = { key -> navigator.push(Route.ApiKindPage(key)) },
                    onOpenNotify = { navigator.push(Route.SystemNotify) },
                    onOpenBackground = { navigator.push(Route.SystemBackground) },
                    onOpenBackup = { navigator.push(Route.SystemBackup) },
                    onOpenStorage = { navigator.push(Route.SystemStorage) },
                    onOpenDeveloper = { navigator.push(Route.SystemDeveloper) },
                )
                Route.Appearance -> AppearanceScreen(
                    mode = mode,
                    onModeChange = onModeChange,
                    onBack = { navigator.pop() },
                    onOpenWallpaper = { navigator.push(Route.AppearanceWallpaper) },
                    onOpenLockWallpaper = { navigator.push(Route.AppearanceLockWallpaper) },
                    onOpenIcons = { navigator.push(Route.AppearanceIcons) },
                    onOpenFonts = { navigator.push(Route.AppearanceFonts(false)) },
                    onOpenEmojiFonts = { navigator.push(Route.AppearanceFonts(true)) },
                    onThemeImported = { homeRev += 1 },
                )
                Route.AppearanceWallpaper -> WallpaperScreen(onBack = { navigator.pop() })
                Route.AppearanceLockWallpaper -> LockWallpaperScreen(onBack = { navigator.pop() })
                Route.AppearanceIcons -> IconsScreen(onBack = { navigator.pop() })
                is Route.AppearanceFonts -> FontsScreen(emoji = route.emoji, onBack = { navigator.pop() })
                Route.Account -> AccountScreen(onBack = { navigator.pop() })
                Route.ApiList -> ApiListScreen(
                    onBack = { navigator.pop() },
                    onOpenPresets = { navigator.push(Route.ApiPresets) },
                    onOpenKind = { key -> navigator.push(Route.ApiKindPage(key)) },
                )
                Route.ApiPresets -> ApiPresetsScreen(
                    onBack = { navigator.pop() },
                    onOpenEdit = { id -> navigator.push(Route.ApiPresetEdit(id)) },
                )
                is Route.ApiKindPage -> ApiKindScreen(
                    kindKey = route.kindKey,
                    onBack = { navigator.pop() },
                    onOpenPresets = { navigator.push(Route.ApiPresets) },
                    onOpenModels = { navigator.push(Route.ApiModelPick(route.kindKey)) },
                    onOpenImageGen = { navigator.push(Route.ApiImageGen) },
                )
                is Route.ApiPresetEdit -> ApiPresetEditScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
                is Route.ApiModelPick -> ApiModelPickScreen(
                    kindKey = route.kindKey,
                    onBack = { navigator.pop() },
                )
                Route.ApiImageGen -> ImageGenScreen(onBack = { navigator.pop() })
                Route.PresetHome -> PresetHomeScreen(
                    onBack = { navigator.pop() },
                    onOpen = { id -> navigator.push(Route.PresetDetail(id)) },
                )
                is Route.PresetDetail -> PresetDetailScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
                Route.WorldbookHome -> WorldbookHomeScreen(
                    onBack = { navigator.pop() },
                    onOpen = { id -> navigator.push(Route.WorldbookDetail(id)) },
                )
                is Route.WorldbookDetail -> WorldbookDetailScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
                // 挂载页是共用页面，只给各 App 里角色的设置页打开，世界书 App 里没有入口
                is Route.WorldbookMount -> WorldbookMountScreen(
                    scene = route.scene,
                    ownerType = route.ownerType,
                    ownerId = route.ownerId,
                    onBack = { navigator.pop() },
                    onCreate = { navigator.push(Route.WorldbookHome) },
                )
                // 屿年记忆总览是屿年的首页，没有返回键，靠系统侧滑返回；右上角「⋯」菜单进向量页、总结页、记忆设置页和检索调试页。
                // 点一行进详情。详情里改过东西后 memoryRev 加一，总览重新读
                Route.YunianMemory -> key(memoryRev) {
                    MemoryHomeScreen(
                        onCreateCharacter = { navigator.push(Route.Chat) },
                        onOpen = { id -> navigator.push(Route.YunianMemoryDetail(id)) },
                        onOpenVector = { navigator.push(Route.YunianVector) },
                        onOpenSummary = { navigator.push(Route.YunianSummary) },
                        onOpenSettings = { navigator.push(Route.YunianMemorySettings) },
                        onOpenDebug = { navigator.push(Route.YunianDebug) },
                    )
                }
                is Route.YunianMemoryDetail -> MemoryDetailScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                    onOpenMemory = { id -> navigator.push(Route.YunianMemoryDetail(id)) },
                    onChanged = { memoryRev += 1 },
                )
                Route.YunianVector -> MemoryVectorScreen(onBack = { navigator.pop() })
                // 总结页：点一行进总结详情，详情里改、恢复、删之后 summaryRev 加一，列表重新读；详情里点引用的记忆跳到那条记忆
                Route.YunianSummary -> key(summaryRev) {
                    MemorySummaryScreen(
                        onBack = { navigator.pop() },
                        onOpen = { id -> navigator.push(Route.YunianSummaryDetail(id)) },
                    )
                }
                is Route.YunianSummaryDetail -> MemorySummaryDetailScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                    onOpenMemory = { id -> navigator.push(Route.YunianMemoryDetail(id)) },
                    onChanged = { summaryRev += 1 },
                )
                // 记忆设置页：向量记忆跳向量页，世界书打开共用挂载页（记忆总结场景、通用），接口跳记忆总结接口页，预设跳预设首页
                Route.YunianMemorySettings -> MemorySettingsScreen(
                    onBack = { navigator.pop() },
                    onOpenVector = { navigator.push(Route.YunianVector) },
                    onOpenMount = {
                        navigator.push(Route.WorldbookMount(PresetScene.MEMORY_SUMMARY, MountOwner.SCENE, 0L))
                    },
                    onOpenApi = { navigator.push(Route.ApiKindPage(ApiKind.MEMORY.key)) },
                    onOpenPreset = { navigator.push(Route.PresetHome) },
                )
                // 检索调试页：列出这个角色的记忆被检索过的每一次，点一行进这一次的详情
                Route.YunianDebug -> MemoryDebugScreen(
                    onBack = { navigator.pop() },
                    onOpen = { requestId -> navigator.push(Route.YunianDebugDetail(requestId)) },
                )
                is Route.YunianDebugDetail -> MemoryDebugDetailScreen(
                    requestId = route.requestId,
                    onBack = { navigator.pop() },
                )
                Route.SystemSettings -> SystemSettingsScreen(
                    onBack = { navigator.pop() },
                    onOpenNotify = { navigator.push(Route.SystemNotify) },
                    onOpenBackground = { navigator.push(Route.SystemBackground) },
                    onOpenBackup = { navigator.push(Route.SystemBackup) },
                    onOpenStorage = { navigator.push(Route.SystemStorage) },
                )
                Route.SystemNotify -> SystemNotifyScreen(
                    onBack = { navigator.pop() },
                    onOpenRingtone = { navigator.push(Route.SystemRingtone) },
                )
                Route.SystemRingtone -> RingtoneScreen(onBack = { navigator.pop() })
                Route.SystemBackground -> BackgroundActivityScreen(onBack = { navigator.pop() })
                Route.SystemBackup -> BackupScreen(onBack = { navigator.pop() })
                Route.SystemStorage -> StorageScreen(onBack = { navigator.pop() })
                Route.SystemDeveloper -> DeveloperScreen(
                    onBack = { navigator.pop() },
                    onOpenSnapshots = { navigator.push(Route.SystemSnapshots) },
                    onOpenManualMemory = { navigator.push(Route.SystemManualMemory) },
                )
                Route.SystemManualMemory -> ManualMemoryScreen(onBack = { navigator.pop() })
                Route.SystemSnapshots -> SnapshotListScreen(
                    onBack = { navigator.pop() },
                    onOpen = { id -> navigator.push(Route.SystemSnapshotDetail(id)) },
                )
                is Route.SystemSnapshotDetail -> SnapshotDetailScreen(
                    requestId = route.requestId,
                    onBack = { navigator.pop() },
                )
                Route.Chat -> ChatApp(
                    onNewCharacter = { isNpc -> navigator.push(Route.CharacterEdit(0L, isNpc)) },
                    onOpenContact = { id -> navigator.push(Route.ContactDetail(id)) },
                    onOpenPersonas = { navigator.push(Route.PersonaList) },
                    onNewPersona = { navigator.push(Route.PersonaEdit(0L)) },
                    onOpenConversation = { id -> navigator.push(Route.ChatConversation(id)) },
                )
                // 对话页（P9-1b）：从「消息」标签点一行会话进来
                is Route.ChatConversation -> ConversationScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
                is Route.ContactDetail -> ContactDetailScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                    onEdit = { navigator.push(Route.CharacterEdit(route.id, false)) },
                    onOpenRelations = { rootId -> navigator.push(Route.Relations(rootId)) },
                )
                is Route.CharacterEdit -> CharacterEditScreen(
                    id = route.id,
                    newIsNpc = route.isNpc,
                    onBack = { navigator.pop() },
                )
                is Route.Relations -> RelationsScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
                Route.PersonaList -> PersonaListScreen(
                    onBack = { navigator.pop() },
                    onNew = { navigator.push(Route.PersonaEdit(0L)) },
                    onEdit = { id -> navigator.push(Route.PersonaEdit(id)) },
                )
                is Route.PersonaEdit -> PersonaEditScreen(
                    id = route.id,
                    onBack = { navigator.pop() },
                )
            }
        }
        // 从音乐软件分享歌曲进来：弹「发给谁」，选完发出并打开那个聊天。放在锁屏和开机画面下面，锁着的时候看不到
        ChatShareLayer(
            text = shareText,
            subject = shareSubject,
            onFinished = onShareHandled,
            onSent = { id -> navigator.openConversation(id) },
        )
        if (locked) {
            LockScreen(onUnlocked = { locked = false })
        }
        if (booting) {
            BootScreen(onFinished = { booting = false })
        }
    }
    }
}
