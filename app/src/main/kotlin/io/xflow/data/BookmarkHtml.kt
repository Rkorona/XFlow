package io.xflow.data

import java.time.Instant

/**
 * Netscape 书签 HTML（`NETSCAPE-Bookmark-file-1`）——
 * 所有浏览器"导出书签"的通用格式，Chrome / Firefox / Safari 互通。
 *
 * 层级映射到 XFlow 的收藏夹路径：
 * - `<DT><H3>前端</H3><DL>…</DL>` 嵌套 → 路径 `工作/前端`
 * - `TAGS` 属性 ↔ `Item.tags`（逗号分隔）
 * - `ADD_DATE`（unix 秒）↔ `Item.createdAt`
 *
 * 解析器是宽容的：浏览器导出的 HTML 大量使用未闭合的 `<DT><p>` 标签，
 * 不能按 XML 解析，只按感兴趣标签的 token 流处理。
 */
object BookmarkHtml {

    const val MIME_TYPE = "text/html"

    data class Parsed(
        val url: String,
        val title: String?,
        val tags: List<String>,
        val folderPath: String?,
        val createdAt: Instant?,
    )

    // ---------------------------------------------------------------- 解析

    private val TOKEN = Regex("<[^>]*>|[^<]+")
    private val ATTR = Regex(
        """\b(href|add_date|tags)\s*=\s*("([^"]*)"|'([^']*)'|([^\s">]+))""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(text: String): List<Parsed> {
        val out = mutableListOf<Parsed>()

        var pendingH3: String? = null       // 等待跟随的 <DL> 的目录名
        val stack = mutableListOf<String?>() // 打开的 DL 层级（null = 无名的根层）
        var pendingA: Triple<String, String, String>? = null // href / add_date / tags
        var h3Builder: StringBuilder? = null
        var aBuilder: StringBuilder? = null

        fun folderPath(): String? = stack.filterNotNull().takeIf { it.isNotEmpty() }?.joinToString("/")

        fun flushA() {
            val (href, addDate, tags) = pendingA!!
            val builder = aBuilder
            val title = builder?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            if (href.isNotBlank()) {
                out += Parsed(
                    url = href,
                    title = title,
                    tags = tags.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    folderPath = folderPath(),
                    createdAt = addDate.toLongOrNull()?.let { Instant.ofEpochSecond(it) },
                )
            }
            pendingA = null
            aBuilder = null
        }

        for (m in TOKEN.findAll(text)) {
            val token = m.value
            if (!token.startsWith("<")) {
                val decoded = decodeEntities(token)
                if (pendingA != null) {
                    (aBuilder ?: StringBuilder().also { aBuilder = it }).append(decoded)
                    // 标题文本一般紧跟 <A>；遇到下一个标签就定型
                } else if (h3Builder != null) {
                    h3Builder.append(decoded)
                }
                continue
            }
            val tag = token.lowercase()
            when {
                tag.startsWith("<a ") || tag.startsWith("<a\t") || tag.startsWith("<a>") -> {
                    // 上一个 <A> 没等到 </A>，宽容处理
                    if (pendingA != null) flushA()
                    pendingA = parseAttrs(token)
                    aBuilder = null
                }

                tag.startsWith("</a") -> if (pendingA != null) flushA()

                tag.startsWith("<h3") -> h3Builder = StringBuilder()
                tag.startsWith("</h3") -> {
                    pendingH3 = h3Builder?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    h3Builder = null
                }

                tag.startsWith("<dl") -> {
                    stack.add(pendingH3)
                    pendingH3 = null
                }
                tag.startsWith("</dl") -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            }
        }
        return out
    }

    private fun parseAttrs(tag: String): Triple<String, String, String> {
        var href = ""
        var addDate = ""
        var tags = ""
        for (m in ATTR.findAll(tag)) {
            val value = decodeEntities(
                m.groupValues[3].ifEmpty { m.groupValues[4].ifEmpty { m.groupValues[5] } },
            )
            when (m.groupValues[1].lowercase()) {
                "href" -> href = value
                "add_date" -> addDate = value
                "tags" -> tags = value
            }
        }
        return Triple(href, addDate, tags)
    }

    // ---------------------------------------------------------------- 序列化

    fun serialize(items: List<Item>, folders: List<Folder>): String {
        val byPath = LinkedHashMap<String, MutableList<Item>>()
        val unfiled = mutableListOf<Item>()
        for (item in items.filter { !it.deleted }) {
            if (item.collections.isEmpty()) unfiled += item
            else item.collections.forEach { byPath.getOrPut(it) { mutableListOf() }.add(item) }
        }
        // 只有书签引用、没有 Folder 实体的旧扁平集合，也当作目录导出
        val allPaths = (folders.filter { !it.deleted }.map { it.path }.toSet() + byPath.keys)
        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        sb.appendLine("<!-- This is an automatically generated file by XFlow. -->")
        sb.appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        sb.appendLine("<TITLE>Bookmarks</TITLE>")
        sb.appendLine("<H1>Bookmarks</H1>")
        sb.appendLine("<DL><p>")

        fun render(path: String?, depth: Int) {
            val indent = "    ".repeat(depth + 1)
            for (child in allPaths.filter { parentOf(it) == path }.sorted()) {
                sb.append(indent).append("<DT><H3>").append(escape(child.substringAfterLast('/')))
                    .append("</H3>\n").append(indent).append("<DL><p>\n")
                render(child, depth + 1)
                sb.append(indent).append("</DL><p>\n")
            }
            for (item in byPath[path].orEmpty().sortedByDescending { it.createdAt }) {
                val attrs = StringBuilder("HREF=\"").append(escape(item.url)).append("\"")
                item.createdAtInstant?.let { attrs.append(" ADD_DATE=\"").append(it.epochSecond).append("\"") }
                if (item.tags.isNotEmpty()) {
                    attrs.append(" TAGS=\"").append(escape(item.tags.joinToString(","))).append("\"")
                }
                sb.append(indent).append("<DT><A ").append(attrs).append(">")
                    .append(escape(item.title ?: item.host))
                    .append("</A>\n")
            }
        }
        render(null, 0)
        for (item in unfiled.sortedByDescending { it.createdAt }) {
            sb.append("    <DT><A HREF=\"").append(escape(item.url)).append("\">")
                .append(escape(item.title ?: item.host))
                .append("</A>\n")
        }
        sb.append("</DL><p>\n")
        return sb.toString()
    }

    private fun parentOf(path: String): String? =
        path.takeIf { '/' in it }?.substringBeforeLast('/')

    // ---------------------------------------------------------------- 实体

    private fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return s
            .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
