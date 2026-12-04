package io.xflow.ui

/** 「未分类」视图的查询串；收藏夹根页的伪收藏夹和单测共用一份。 */
internal const val UNFILED_QUERY = "is:unfiled"

/**
 * 搜索框里的操作符解析。
 *
 * 支持的语法刻意保持最小：
 *  - `#标签`：按标签筛选
 *  - `folder:工作/前端`：按收藏夹筛选
 *  - `site:github.com`：按域名（含子域名）
 *  - `is:untagged`：只看没打标签的条目
 *  - `is:unfiled`：只看不属于任何收藏夹的条目（与收藏夹页顶部的「未分类」同一口径）
 *  - 其余词仍然走标题/URL/摘要/标签/收藏夹的 LIKE
 *
 * 操作符只在**空格分隔的 token** 里识别，所以 `c#`、`http://x/a:b` 不会被误判。
 * 显式点选的标签/收藏夹 chip 优先于同名的操作符（见 AppViewModel）。
 */
internal data class SearchQuery(
    val text: String = "",
    val tag: String? = null,
    val folder: String? = null,
    val site: String? = null,
    val untagged: Boolean = false,
    /** 不属于任何收藏夹（`collections` 为空）。 */
    val unfiled: Boolean = false,
    val favorite: Boolean = false,
    /** true = 已读，false = 未读，null = 不限。 */
    val readState: Boolean? = null,
    val highlighted: Boolean = false,
    val broken: Boolean = false,
) {
    val isEmpty: Boolean
        get() = text.isBlank() && tag == null && folder == null && site == null &&
            !untagged && !unfiled && !favorite && readState == null && !highlighted && !broken

    companion object {
        fun parse(raw: String?): SearchQuery {
            if (raw.isNullOrBlank()) return SearchQuery()
            var tag: String? = null
            var folder: String? = null
            var site: String? = null
            var untagged = false
            var unfiled = false
            var favorite = false
            var readState: Boolean? = null
            var highlighted = false
            var broken = false
            val words = mutableListOf<String>()

            for (token in raw.trim().split(WHITESPACE)) {
                if (token.isEmpty()) continue
                when {
                    token.startsWith("#") && token.length > 1 -> tag = token.drop(1)
                    token.startsWith("folder:", ignoreCase = true) && token.length > 7 ->
                        folder = token.substring(7).trim('/').ifBlank { null }
                    token.startsWith("site:", ignoreCase = true) && token.length > 5 ->
                        site = normalizeSite(token.substring(5))
                    token.equals("is:untagged", ignoreCase = true) -> untagged = true
                    token.equals("is:unfiled", ignoreCase = true) ||
                        token.equals("is:nofolder", ignoreCase = true) -> unfiled = true
                    token.equals("is:favorite", ignoreCase = true) ||
                        token.equals("is:starred", ignoreCase = true) -> favorite = true
                    token.equals("is:unread", ignoreCase = true) -> readState = false
                    token.equals("is:read", ignoreCase = true) -> readState = true
                    token.equals("is:highlighted", ignoreCase = true) -> highlighted = true
                    token.equals("is:broken", ignoreCase = true) -> broken = true
                    else -> words += token
                }
            }
            return SearchQuery(
                text = words.joinToString(" "),
                tag = tag,
                folder = folder,
                site = site,
                untagged = untagged,
                unfiled = unfiled,
                favorite = favorite,
                readState = readState,
                highlighted = highlighted,
                broken = broken,
            )
        }

        private val WHITESPACE = Regex("\\s+")

        private fun normalizeSite(raw: String): String? =
            raw.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .lowercase()
                .ifBlank { null }
    }
}

/** 收藏夹内页的本地过滤：与首页搜索同一套字段（标题/URL/摘要/标签/收藏夹）。 */
internal fun io.xflow.data.Item.matchesQuery(raw: String): Boolean {
    val q = raw.trim()
    if (q.isEmpty()) return true
    return title?.contains(q, ignoreCase = true) == true ||
        url.contains(q, ignoreCase = true) ||
        excerpt?.contains(q, ignoreCase = true) == true ||
        tags.any { it.contains(q, ignoreCase = true) } ||
        collections.any { it.contains(q, ignoreCase = true) }
}

/** 在查询串里切换一个 token（首页「收藏 / 未读」chips 用）。 */
internal fun toggleQueryToken(raw: String, token: String): String {
    val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
    if (tokens.any { it.equals(token, ignoreCase = true) }) {
        tokens.removeAll { it.equals(token, ignoreCase = true) }
    } else {
        tokens += token
    }
    return tokens.joinToString(" ")
}
