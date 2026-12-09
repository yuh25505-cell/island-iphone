package com.island.phone.core.nav

sealed interface Route {
    data object Home : Route
    data object Settings : Route
    data object Account : Route
    data object ApiList : Route
    data object ApiPresets : Route
    data class ApiKindPage(val kindKey: String) : Route
    data class ApiPresetEdit(val id: String) : Route
    data class ApiModelPick(val kindKey: String) : Route
    data object ApiImageGen : Route
    data object PresetHome : Route
    data class PresetDetail(val id: Long) : Route
    data object WorldbookHome : Route
    data class WorldbookDetail(val id: Long) : Route
    data class WorldbookMount(val scene: String, val ownerType: Int, val ownerId: Long) : Route
    data object YunianMemory : Route
    data class YunianMemoryDetail(val id: Long) : Route
    data object YunianVector : Route
    data object YunianSummary : Route
    data class YunianSummaryDetail(val id: Long) : Route
    data object YunianMemorySettings : Route
    data object YunianDebug : Route
    data class YunianDebugDetail(val requestId: String) : Route
    data object SystemSettings : Route
    data object SystemNotify : Route
    data object SystemRingtone : Route
    data object SystemBackground : Route
    data object SystemBackup : Route
    data object SystemStorage : Route
    data object SystemDeveloper : Route
    data object SystemManualMemory : Route
    data object SystemSnapshots : Route
    data class SystemSnapshotDetail(val requestId: String) : Route
    data object Appearance : Route
    data object AppearanceWallpaper : Route
    data object AppearanceLockWallpaper : Route
    data object AppearanceIcons : Route
    data class AppearanceFonts(val emoji: Boolean) : Route
    data object Chat : Route
    data class ChatConversation(val id: Long) : Route
    data class ContactDetail(val id: Long) : Route
    data class CharacterEdit(val id: Long, val isNpc: Boolean) : Route
    data class Relations(val id: Long) : Route
    data object PersonaList : Route
    data class PersonaEdit(val id: Long) : Route
}
