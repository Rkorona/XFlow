package io.xflow.data

/**
 * 重复书签检测。
 *
 * 只做**保守的 URL 变体**分组，不按标题猜：
 *  - http / https
 *  - www. / m. / mobile. / amp. 前缀
 *  - 尾部 `/`、`/amp`
 *  - `?amp=1`
 *  - youtu.be / youtube.com/shorts → watch?v=
 *  - twitter.com / x.com
 *
 * 同 host 不同 path/query 不会合并；最终由用户在多选面板里确认。
 */
object Duplicates {

    data class Group(val key: String, val items: List<Item>)

    fun find(items: List<Item>): List<Group> =
        items.asSequence()
            .filter { !it.deleted }
            .mapNotNull { item -> key(item.url)?.let { it to item } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
            .map { (key, group) -> Group(key, group.sortedBy { it.createdAt }) }
            .sortedWith(compareByDescending<Group> { it.items.size }.thenBy { it.key })

    fun key(rawUrl: String): String? {
        val canonical = runCatching { Canonicalizer.canonicalize(rawUrl) }.getOrNull() ?: return null
        val schemeEnd = canonical.indexOf("://")
        if (schemeEnd < 0) return canonical
        var rest = canonical.substring(schemeEnd + 3)
        val split = rest.indexOfFirst { it == '/' || it == '?' }
        var host = if (split >= 0) rest.substring(0, split) else rest
        var pathQuery = if (split >= 0) rest.substring(split) else "/"

        host = host.lowercase()
            .removePrefix("www.")
            .removePrefix("m.")
            .removePrefix("mobile.")
            .removePrefix("amp.")

        if (host == "youtu.be") {
            val id = pathQuery.trimStart('/').substringBefore('?').substringBefore('/')
            if (id.isNotBlank()) return "youtube.com/watch?v=$id"
        }
        if (host == "youtube.com" || host == "www.youtube.com") {
            if (pathQuery.startsWith("/shorts/")) {
                val id = pathQuery.removePrefix("/shorts/").substringBefore('?').substringBefore('/')
                if (id.isNotBlank()) return "youtube.com/watch?v=$id"
            }
        }
        if (host == "twitter.com") host = "x.com"

        val rawPath = pathQuery.substringBefore('?')
        val rawQuery = pathQuery.substringAfter('?', "")
        var path = rawPath
        if (path.endsWith("/amp")) path = path.removeSuffix("/amp")
        path = path.trimEnd('/').ifEmpty { "/" }
        val query = rawQuery.split('&')
            .filter { it.isNotBlank() }
            .filterNot { it.substringBefore('=') == "amp" }
            .sorted()
            .joinToString("&")
        return host + path + if (query.isNotEmpty()) "?$query" else ""
    }
}
