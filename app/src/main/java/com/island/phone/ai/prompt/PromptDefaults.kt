package com.island.phone.ai.prompt

object PromptDefaults {

    fun defaultModule(slot: PromptSlot): PromptModule = PromptModule(
        id = slot.key,
        slot = slot,
        group = slot.group,
        title = slot.label,
        enabled = slot.defaultEnabled,
        text = slot.defaultText,
        task = slot.task,
    )

    fun modules(): List<PromptModule> = PromptSlot.values().map { defaultModule(it) }

    fun preset(): PromptPreset = PromptPreset(DEFAULT_PRESET_ID, "默认预设", modules())

    fun fresh(id: String, name: String): PromptPreset = PromptPreset(id, name, modules())
}
