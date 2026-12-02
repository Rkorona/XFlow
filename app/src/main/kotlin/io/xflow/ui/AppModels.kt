package io.xflow.ui

// 列表筛选与墓碑清理相关的视图模型数据。

data class ListFilter(
    val query: String = "",
    val collection: String? = null,
    val tag: String? = null,
)

/** [aged]：超过安全期（默认 30 天）的墓碑；[total]：全部已推送的墓碑。 */
data class Purgeable(val total: Int = 0, val aged: Int = 0)
