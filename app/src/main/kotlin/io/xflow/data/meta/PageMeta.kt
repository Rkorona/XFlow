package io.xflow.data.meta

/**
 * 从页面里抓到的元数据。所有字段都可能为空 —— 很多站点没有 OpenGraph。
 */
data class PageMeta(
    val title: String? = null,
    val description: String? = null,
    val image: String? = null,
    val icon: String? = null,
    val siteName: String? = null,
) {
    val isEmpty: Boolean
        get() = title == null && description == null && image == null && icon == null
}
