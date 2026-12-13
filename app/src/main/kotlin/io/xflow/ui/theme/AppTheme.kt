package io.xflow.ui.theme

/**
 * XFlow 内置 M3E 主题列表。
 *
 * 每套主题拥有独立的完整色彩角色（含 Light / Dark / Fixed / surfaceContainer*）
 * 与形状梯度，共用 [io.xflow.ui.XFlowMotionScheme] 动效体系。
 */
enum class AppTheme(
    val id: String,
    val label: String,
    val tagline: String,
) {
    SILICON_TEAL(
        id = "silicon_teal",
        label = "硅青",
        tagline = "冷静青绿 · 石质中性色",
    ),
    TERRACOTTA(
        id = "terracotta",
        label = "赤陶",
        tagline = "暖调陶土 · 象牙纸感",
    );

    companion object {
        fun fromId(id: String?): AppTheme =
            entries.firstOrNull { it.id == id } ?: SILICON_TEAL
    }
}
