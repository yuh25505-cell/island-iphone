package com.island.phone.data.settings

import com.island.phone.net.FormatTier

// 这个功能真正用哪一档：手动选了就按手动的；选「自动」就用测试连接探测到的；没探测过按纯文字。
// 依据《07_输出格式总表》第八部分
fun ApiKindConfig.resolvedTier(): FormatTier {
    if (formatTier != FormatTier.AUTO) return formatTier
    return probedTier ?: FormatTier.PLAIN
}

// 接口格式、地址、密钥、模型都没变，才算同一个接口
fun ApiKindConfig.sameConnection(other: ApiKindConfig): Boolean =
    format == other.format &&
        baseUrl.trim() == other.baseUrl.trim() &&
        apiKey.trim() == other.apiKey.trim() &&
        model.trim() == other.model.trim()

// 保存前处理：换了接口、密钥或模型，之前探测到的档位作废，等下次测试连接重新探测。
// 不按模型名字猜：中转站的能力和官方不一样
fun ApiKindConfig.forSaving(previous: ApiKindConfig?): ApiKindConfig {
    if (previous == null) return this
    return if (sameConnection(previous)) this else copy(probedTier = null)
}

// 设置页「格式保障」那一行右边显示的字
fun ApiKindConfig.tierValueText(): String {
    if (formatTier != FormatTier.AUTO) return formatTier.label
    val probed = probedTier ?: return FormatTier.AUTO.label
    return "${FormatTier.AUTO.label}（第 ${probed.level} 档）"
}
