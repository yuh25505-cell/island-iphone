package com.island.phone.ai.prompt

const val DEFAULT_PRESET_ID = "default"

// A 是静态基础，B 是每轮动态，C 是任务指令。三组只是默认的归属，用户可以把任何条目拖到任何一组、任何位置
enum class PromptGroup { A, B, C }

// 提示词里的内置条目。
// key 只是存档里认条目用的编号，和文档里的 A1–A12 不是一回事，也和显示顺序无关；
// 显示的默认顺序就是下面这些条目从上到下的顺序。已经存在的编号不能改，改了旧预设会认不出
// hasText：这一条有没有可以编辑的文字（读取类条目里的文字是「说明」，写给模型看这一块怎么用）
// reads：这一条的内容每轮由「共用读取流程」交进来，取不到就整条跳过
// modelTitle：发给模型的标题，和页面上显示的名字分开；空表示不加标题，原样拼入
// task：只在某个 App 的任务里才拼进去，空表示所有任务都拼
enum class PromptSlot(
    val key: String,
    val label: String,
    val group: PromptGroup,
    val modelTitle: String,
    val hasText: Boolean,
    val reads: Boolean,
    val defaultText: String = "",
    val defaultEnabled: Boolean = true,
    val task: String? = null,
) {
    WORLD_TOP("A1", "世界书·最高", PromptGroup.A, "", false, true),
    WORLD_SETTING("A7", "岛屿机世界设定", PromptGroup.A, "{{char}}的世界", true, false, WORLD_SETTING_TEXT),
    SYSTEM_CORE("A2", "角色的生活与底线", PromptGroup.A, "{{char}}的人生", true, false, SYSTEM_CORE_TEXT),
    REALNESS("A8", "真人感细则", PromptGroup.A, "人是怎么活着的", true, false, REALNESS_TEXT),
    CHAT_HABIT("A9", "手机聊天习惯", PromptGroup.A, "手机上的说话方式", true, false, CHAT_HABIT_TEXT),
    STYLE("A3", "语言与文风规则", PromptGroup.A, "语言", true, false, STYLE_TEXT),
    BANNED("A10", "禁用表达清单", PromptGroup.A, "不会出现的说法", true, false, BANNED_TEXT),
    HARMONY("A11", "世界书协同说明", PromptGroup.A, "几段设定之间", true, false, HARMONY_TEXT),
    MODEL_TUNE("A12", "模型微调", PromptGroup.A, "写法校准", true, false, A_TUNE_TEXT),
    WORLD_BEFORE("A4", "世界书·前", PromptGroup.A, "", false, true),
    CHARACTER("A5", "当前角色资料", PromptGroup.A, "{{char}}", true, true, A_CHARACTER_TEXT),
    USER("A6", "用户资料", PromptGroup.A, "{{user}}", true, true, A_USER_TEXT),
    MEMORY("B1", "记忆", PromptGroup.B, "{{char}}记得的事", true, true, B_MEMORY_TEXT),
    WORLD_MIDDLE("B2", "世界书·中", PromptGroup.B, "", false, true),
    STATE("B3", "角色当前状态", PromptGroup.B, "{{char}}此刻", true, true, B_STATE_TEXT),
    TIME("B4", "时间与上次对话", PromptGroup.B, "现在", true, true, B_TIME_TEXT),
    DRIVE("B5", "内在驱动", PromptGroup.B, "{{char}}心里", true, true, B_DRIVE_TEXT, defaultEnabled = false),
    LINKS("B6", "联动区块", PromptGroup.B, "最近", true, true, B_LINKS_TEXT),
    PLANS("B7", "计划与提醒", PromptGroup.B, "约好的事", true, true, B_PLANS_TEXT),
    WORLD_AFTER("B8", "世界书·后", PromptGroup.B, "", false, true),

    // 任务指令·私聊（只在聊天任务里拼）。输出格式放在这一组的最后
    CHAT_SCENE("C1", "聊天·场景说明", PromptGroup.C, "这一次", true, false, C_CHAT_SCENE_TEXT, task = "chat"),
    CHAT_READ("C2", "聊天·读聊天记录", PromptGroup.C, "怎么看聊天记录", true, false, C_CHAT_READ_TEXT, task = "chat"),
    CHAT_TYPES("C3", "聊天·消息类型怎么写", PromptGroup.C, "每种消息怎么发", true, false, C_CHAT_TYPES_TEXT, task = "chat"),
    CHAT_SILENT("C4", "聊天·看了不回", PromptGroup.C, "看了不回", true, false, C_CHAT_SILENT_TEXT, task = "chat"),
    CHAT_EXAMPLES("C5", "聊天·正反例", PromptGroup.C, "对照", true, false, C_CHAT_EXAMPLES_TEXT, task = "chat"),
    CHAT_CHECK("C6", "聊天·发送前检查", PromptGroup.C, "发出去之前", true, false, C_CHAT_CHECK_TEXT, task = "chat"),
    CHAT_FORMAT("C7", "聊天·输出格式", PromptGroup.C, "输出格式", true, false, C_CHAT_FORMAT_TEXT, task = "chat"),

    // 任务指令·群聊（只在群聊任务里拼）
    GROUP_SCENE("C8", "群聊·场景说明", PromptGroup.C, "这一次", true, false, C_GROUP_SCENE_TEXT, task = "group"),
    GROUP_READ("C9", "群聊·读群聊记录", PromptGroup.C, "怎么看群聊记录", true, false, C_GROUP_READ_TEXT, task = "group"),
    GROUP_RULES("C10", "群聊·发言规则", PromptGroup.C, "群里怎么说话", true, false, C_GROUP_RULES_TEXT, task = "group"),
    GROUP_EXAMPLES("C11", "群聊·正反例", PromptGroup.C, "对照", true, false, C_GROUP_EXAMPLES_TEXT, task = "group"),
    GROUP_CHECK("C12", "群聊·发送前检查", PromptGroup.C, "发出去之前", true, false, C_GROUP_CHECK_TEXT, task = "group"),
    GROUP_FORMAT("C13", "群聊·输出格式", PromptGroup.C, "输出格式", true, false, C_GROUP_FORMAT_TEXT, task = "group"),

    // 任务指令·主动发消息（只在主动发消息任务里拼，输出格式写在同一条里）
    CHAT_ACTIVE("C14", "主动发消息", PromptGroup.C, "这一次", true, false, C_ACTIVE_TEXT, task = "chat_active"),

    // 任务指令·相遇（只在相遇任务里拼）。四种文风四选一，默认只开「跟随场景」
    ENC_SCENE("C15", "相遇·场景说明", PromptGroup.C, "这一次", true, false, C_ENC_SCENE_TEXT, task = "encounter"),
    ENC_STYLE_A("C16", "相遇·文风·第一人称体验", PromptGroup.C, "这一场怎么写", true, false, C_ENC_STYLE_A_TEXT, defaultEnabled = false, task = "encounter"),
    ENC_STYLE_B("C17", "相遇·文风·第一人称面对面", PromptGroup.C, "这一场怎么写", true, false, C_ENC_STYLE_B_TEXT, defaultEnabled = false, task = "encounter"),
    ENC_STYLE_C("C18", "相遇·文风·第三人称旁白", PromptGroup.C, "这一场怎么写", true, false, C_ENC_STYLE_C_TEXT, defaultEnabled = false, task = "encounter"),
    ENC_STYLE_D("C19", "相遇·文风·跟随场景", PromptGroup.C, "这一场怎么写", true, false, C_ENC_STYLE_D_TEXT, task = "encounter"),
    ENC_LENGTH("C20", "相遇·篇幅与节奏", PromptGroup.C, "篇幅与节奏", true, false, C_ENC_LENGTH_TEXT, task = "encounter"),
    ENC_ACTION("C21", "相遇·动作与对话", PromptGroup.C, "动作与对话", true, false, C_ENC_ACTION_TEXT, task = "encounter"),
    ENC_NOT_USER("C22", "相遇·不替用户行动", PromptGroup.C, "不替{{user}}行动", true, false, C_ENC_NOT_USER_TEXT, task = "encounter"),
    ENC_CONTINUITY("C23", "相遇·场景与时间连贯", PromptGroup.C, "场景与时间", true, false, C_ENC_CONTINUITY_TEXT, task = "encounter"),
    ENC_INFER("C24", "相遇·从经历推言行", PromptGroup.C, "{{char}}会怎么做", true, false, C_ENC_INFER_TEXT, task = "encounter"),
    ENC_EXAMPLES("C25", "相遇·正反例", PromptGroup.C, "对照", true, false, C_ENC_EXAMPLES_TEXT, task = "encounter"),
    ENC_FORMAT("C26", "相遇·输出格式", PromptGroup.C, "输出格式", true, false, C_ENC_FORMAT_TEXT, task = "encounter"),

    // 任务指令·相遇记忆总结（相遇结束后单独发的一次请求，输出格式写在同一条里）
    ENC_SUMMARY("C27", "相遇记忆总结", PromptGroup.C, "这一次", true, false, SUMMARY_MEET_TEXT, task = "encounter_summary"),

    // 任务指令·栖迟·梦境文游（只在梦境文游任务里拼）。输出格式放在这一组的最后
    DREAM_RULES("C28", "栖迟·文游规则", PromptGroup.C, "这一次", true, false, C_DREAM_RULES_TEXT, task = "dream"),
    DREAM_OPENING("C29", "栖迟·开场", PromptGroup.C, "开头怎么写", true, false, C_DREAM_OPENING_TEXT, task = "dream"),
    DREAM_OPTIONS("C30", "栖迟·选项写法", PromptGroup.C, "选项怎么写", true, false, C_DREAM_OPTIONS_TEXT, task = "dream"),
    DREAM_ENDING("C31", "栖迟·分支与结局", PromptGroup.C, "分支与结局", true, false, C_DREAM_ENDING_TEXT, task = "dream"),
    DREAM_PACE("C32", "栖迟·节奏与篇幅", PromptGroup.C, "节奏与篇幅", true, false, C_DREAM_PACE_TEXT, task = "dream"),
    DREAM_FORMAT("C33", "栖迟·输出格式", PromptGroup.C, "输出格式", true, false, C_DREAM_FORMAT_TEXT, task = "dream"),

    // 任务指令·栖迟·if 线番外、番外小剧场、梦境记忆总结（各自单独一次请求，输出格式写在同一条里）
    DREAM_IF("C34", "栖迟·if线番外", PromptGroup.C, "这一次", true, false, C_DREAM_IF_TEXT, task = "dream_if"),
    DREAM_THEATER("C35", "栖迟·番外小剧场", PromptGroup.C, "这一次", true, false, C_DREAM_THEATER_TEXT, task = "dream_theater"),
    DREAM_SUMMARY("C36", "栖迟·梦境记忆总结", PromptGroup.C, "这一次", true, false, SUMMARY_DREAM_TEXT, task = "dream_summary"),
    ;

    // 世界书这类：不加标题，也没有说明，读到什么就原样拼入
    val rawBlock: Boolean get() = reads && !hasText

    companion object {
        fun fromKey(key: String?): PromptSlot? = values().firstOrNull { it.key == key }
    }
}

// 任务指令属于哪个 App。条目里的 task 就是这里的 key
enum class PromptTask(val key: String, val label: String, val defaultText: String = "") {
    CHAT("chat", "聊天"),
    GROUP("group", "群聊"),
    CHAT_ACTIVE("chat_active", "主动发消息"),
    ENCOUNTER("encounter", "相遇"),
    ENCOUNTER_SUMMARY("encounter_summary", "相遇记忆总结"),
    CALENDAR("calendar", "日历"),
    YEARBOOK("yearbook", "屿年"),
    FORUM("forum", "论坛"),
    NOVEL("novel", "文学城"),
    COUPLE("couple", "情侣空间"),
    DREAM("dream", "栖迟·梦境文游"),
    DREAM_IF("dream_if", "栖迟·if线番外"),
    DREAM_THEATER("dream_theater", "栖迟·番外小剧场"),
    DREAM_SUMMARY("dream_summary", "栖迟·梦境记忆总结"),
    DELIVERY("delivery", "美团"),
    CHECK("check", "查岗"),
    DRIVE_WAKE("drive_wake", "内在驱动·醒来"),
    ;

    companion object {
        fun fromKey(key: String?): PromptTask? = values().firstOrNull { it.key == key }
    }
}

// 一个条目。title 是页面上显示的名字（内置条目固定用 slot 的名字），modelTitle 是发给模型的标题，
// 空表示用默认的：内置条目用 slot 里写好的，自己新增的用自己起的名字。
// history 是这一条的文字最近几个旧版本，给「撤销」用
data class PromptModule(
    val id: String,
    val slot: PromptSlot?,
    val group: PromptGroup,
    val title: String,
    val enabled: Boolean,
    val text: String,
    val modelTitle: String? = null,
    val task: String? = null,
    val history: List<String> = emptyList(),
) {
    val builtin: Boolean get() = slot != null
    val name: String get() = slot?.label ?: title.ifBlank { "未命名" }
    val hasText: Boolean get() = slot == null || slot.hasText
    val reads: Boolean get() = slot?.reads == true
    val rawBlock: Boolean get() = slot?.rawBlock == true

    // 发给模型的标题，空表示不加标题
    val sendTitle: String
        get() {
            if (rawBlock) return ""
            val custom = modelTitle
            if (custom != null && custom.isNotBlank()) return custom
            return slot?.modelTitle ?: name
        }

    // 默认的发给模型的标题，用来判断用户有没有改过
    val defaultSendTitle: String get() = slot?.modelTitle ?: name
}

data class PromptPreset(
    val id: String,
    val name: String,
    val modules: List<PromptModule>,
) {
    val displayName: String get() = name.ifBlank { "未命名" }

    fun module(id: String): PromptModule? = modules.firstOrNull { it.id == id }

    fun groupModules(group: PromptGroup): List<PromptModule> = modules.filter { it.group == group }

    fun withModule(updated: PromptModule): PromptPreset =
        copy(modules = modules.map { if (it.id == updated.id) updated else it })

    fun withoutModule(id: String): PromptPreset = copy(modules = modules.filter { it.id != id })

    // 所有条目的位置都由用户自己排，没有固定位置，只受所在这一组的头尾限制
    fun canMove(id: String, delta: Int): Boolean {
        val m = module(id) ?: return false
        val list = groupModules(m.group)
        val from = list.indexOfFirst { it.id == id }
        return from + delta in list.indices
    }

    fun moved(id: String, delta: Int): PromptPreset {
        if (!canMove(id, delta)) return this
        val m = module(id) ?: return this
        val list = groupModules(m.group).toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val item = list.removeAt(from)
        list.add(from + delta, item)
        return withGroupList(m.group, list)
    }

    // 换到另一组，放在那一组的最后。内置条目和自己新增的都可以换
    fun movedToGroup(id: String, group: PromptGroup): PromptPreset {
        val m = module(id) ?: return this
        if (m.group == group) return this
        return placed(id, group, Int.MAX_VALUE)
    }

    // 把一条放到指定的组、指定的第几个位置（位置按「拿掉它之后」的那一组来数），拖动排序用
    fun placed(id: String, group: PromptGroup, index: Int): PromptPreset {
        val m = module(id) ?: return this
        val rest = copy(modules = modules.filter { it.id != id })
        val list = rest.groupModules(group).toMutableList()
        list.add(index.coerceIn(0, list.size), m.copy(group = group))
        return rest.withGroupList(group, list)
    }

    private fun withGroupList(group: PromptGroup, list: List<PromptModule>): PromptPreset =
        copy(modules = PromptGroup.values().flatMap { g -> if (g == group) list else groupModules(g) })
}
