package io.xflow.data.meta

import java.net.URI

/** 摘要上限（字符）。与扩展端 `item.js` 的 `EXCERPT_MAX` 保持一致。 */
internal const val EXCERPT_MAX = 600

/**
 * 摘要截断：超过 [max] 时优先切在**最后一个句末/换行**处，再退回空格，最后硬切。
 *
 * 直接 `take(max)` 会把一句话切在中间（推文、小说简介尤其明显），
 * 看上去像抓坏了一半。规则必须与扩展端 `clipExcerpt` 逐字一致（两端同一套条目结构）。
 */
internal fun clipExcerpt(text: String, max: Int = EXCERPT_MAX): String {
    if (text.length <= max) return text
    // 留 1 个字符给省略号，结果长度仍然 ≤ max
    val head = text.substring(0, max - 1)
    val min = max * 6 / 10
    var cut = -1
    for (i in head.indices.reversed()) {
        if (i < min) break
        val c = head[i]
        val isTerminator = c in "。！？!?…" || c == '\n' ||
            // 英文句号只有当它是句尾才算，否则 "3.5" 这种数字会被切掉
            (c == '.' && (i + 1 >= head.length || head[i + 1].isWhitespace()))
        if (isTerminator) {
            cut = i
            break
        }
    }
    if (cut < 0) {
        val space = maxOf(head.lastIndexOf(' '), head.lastIndexOf('　'))
        if (space >= min) cut = space
    }
    val body = if (cut >= 0) head.substring(0, cut + 1) else head
    return body.trimEnd() + "…"
}

/**
 * 只解析 `<head>` 里跟元数据有关的标签，**不做完整 HTML 解析**。
 *
 * 为什么不用 Jsoup：这里需要的是「从任意脏 HTML 里捞出 og/meta/title/icon」，
 * 用不依赖 DOM 的扫描器反而更抗畸形标记，而且能保证纯 JVM 可单测
 * （Android 单测跑不了 Robolectric 以外的东西）。
 *
 * 解析顺序按"质量"排：OpenGraph > Twitter Card > 普通 meta / `<title>`。
 * `<title>` 常带站名后缀，所以优先级最低。
 */
object PageParser {

    /** 只扫前面这一段，防止有人把整张 50MB 的 base64 图片塞在 head 后面。 */
    private const val MAX_SCAN = 200_000
    private const val TITLE_MAX = 300

    private val TITLE_TAG = Regex(
        "<title[^>]*>(.*?)</title>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val HEAD_END = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
    private val META_TAG = Regex("<meta\\b([^>]*?)/?>", RegexOption.IGNORE_CASE)
    private val LINK_TAG = Regex("<link\\b([^>]*?)/?>", RegexOption.IGNORE_CASE)
    private val BASE_TAG = Regex("<base\\b([^>]*?)/?>", RegexOption.IGNORE_CASE)
    private val ATTR = Regex(
        """([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'`=<>]+))""",
    )
    private val ENTITY = Regex("&(#[0-9]+|#[xX][0-9A-Fa-f]+|[A-Za-z][A-Za-z0-9]*);")
    private val WHITESPACE = Regex("[\\s\\u00a0]+")

    fun parse(html: String, pageUrl: String): PageMeta {
        val head = headOf(html)

        // <base href> 会改变相对链接的解析基准
        val base = BASE_TAG.find(head)
            ?.let { parseAttrs(it.groupValues[1])["href"] }
            ?.let { resolve(pageUrl, it) }
            ?: pageUrl

        var ogTitle: String? = null
        var twTitle: String? = null
        var ogDesc: String? = null
        var twDesc: String? = null
        var plainDesc: String? = null
        var ogImage: String? = null
        var twImage: String? = null
        var microImage: String? = null
        var siteName: String? = null

        for (tag in META_TAG.findAll(head)) {
            val attrs = parseAttrs(tag.groupValues[1])
            val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"] ?: "")
                .lowercase()
                .trim()
            if (key.isEmpty()) continue
            val content = attrs["content"]?.let(::cleanText)?.takeIf { it.isNotEmpty() } ?: continue

            when (key) {
                "og:title" -> ogTitle = ogTitle ?: content
                "twitter:title" -> twTitle = twTitle ?: content
                "og:description" -> ogDesc = ogDesc ?: content
                "twitter:description" -> twDesc = twDesc ?: content
                "description" -> plainDesc = plainDesc ?: content
                "og:image", "og:image:url", "og:image:secure_url" -> ogImage = ogImage ?: content
                "twitter:image", "twitter:image:src" -> twImage = twImage ?: content
                // 没有 OpenGraph 的站常见的几种老写法（schema.org microdata / 缩略图）
                "image", "thumbnail", "thumbnailurl" -> microImage = microImage ?: content
                "og:site_name" -> siteName = siteName ?: content
            }
        }

        val title = (ogTitle
            ?: twTitle
            ?: TITLE_TAG.find(head)?.groupValues?.get(1)?.let(::cleanText))
            ?.take(TITLE_MAX)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        // <title> 常常长成 "文章标题 - 站点名"，只在没有 og/twitter 时才用
        val description = (ogDesc ?: twDesc ?: plainDesc)
            ?.let(::clipExcerpt)
            ?.takeIf { it.isNotEmpty() }

        // 优先级：OpenGraph > Twitter Card > <link rel="image_src"> > itemprop/thumbnail。
        // 故意不拿 apple-touch-icon / favicon 当封面：它们是方形小图，16:9 裁切会很难看，
        // 没封面时由 UI 用 favicon 画占位封面。
        val image = (ogImage ?: twImage ?: pickImageSrc(head) ?: microImage)
            ?.let { resolve(base, it) }

        return PageMeta(
            title = title,
            description = description,
            image = image,
            icon = pickIcon(head, base),
            siteName = siteName,
        )
    }

    // ---------------------------------------------------------------- 内部

    private fun headOf(html: String): String {
        val capped = if (html.length > MAX_SCAN) html.substring(0, MAX_SCAN) else html
        val end = HEAD_END.find(capped) ?: return capped
        return capped.substring(0, end.range.last + 1)
    }

    /** 老式 `<link rel="image_src" href="...">`（Facebook 早期的缩略图约定）。 */
    private fun pickImageSrc(head: String): String? {
        for (tag in LINK_TAG.findAll(head)) {
            val attrs = parseAttrs(tag.groupValues[1])
            val rel = attrs["rel"]?.lowercase()?.trim() ?: continue
            if (rel != "image_src") continue
            attrs["href"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    private fun pickIcon(head: String, base: String): String? {
        var apple: String? = null
        var plain: String? = null
        var shortcut: String? = null

        for (tag in LINK_TAG.findAll(head)) {
            val attrs = parseAttrs(tag.groupValues[1])
            val rel = attrs["rel"]?.lowercase()?.trim() ?: continue
            val href = attrs["href"]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            when {
                rel.contains("apple-touch-icon") -> apple = apple ?: href
                rel == "icon" -> plain = plain ?: href
                rel.contains("icon") -> shortcut = shortcut ?: href
            }
        }
        // apple-touch-icon 通常是 180x180，显示效果最好
        return (apple ?: plain ?: shortcut)?.let { resolve(base, it) }
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val out = HashMap<String, String>(4)
        for (m in ATTR.findAll(raw)) {
            val name = m.groupValues[1].lowercase()
            if (name in out) continue
            val value = m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[4] }
            out[name] = value
        }
        return out
    }

    private fun cleanText(raw: String): String =
        collapseWhitespace(decodeEntities(raw)).trim()

    private fun collapseWhitespace(s: String): String = WHITESPACE.replace(s, " ")

    /** 只处理常见实体 —— 足够把标题/描述洗干净，且不引入依赖。 */
    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return ENTITY.replace(s) { m ->
            val body = m.groupValues[1]
            when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    codePoint(body.drop(2).toIntOrNull(16)) ?: m.value
                body.startsWith("#") ->
                    codePoint(body.drop(1).toIntOrNull()) ?: m.value
                else -> NAMED_ENTITIES[body.lowercase()] ?: m.value
            }
        }
    }

    private fun codePoint(cp: Int?): String? {
        if (cp == null || cp <= 0 || cp > 0x10FFFF) return null
        return runCatching { String(Character.toChars(cp)) }.getOrNull()
    }

    /**
     * 相对 URL 解析。拒绝 `data:` / `javascript:` 这类不应进收藏的引用。
     * 空格要先编码，否则 `URI` 会直接抛异常。
     */
    fun resolve(base: String, ref: String): String? {
        val r = ref.trim()
        if (r.isEmpty()) return null
        val lower = r.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("javascript:") || lower.startsWith("about:")) {
            return null
        }
        val absolute = if (r.startsWith("//")) "https:$r" else r
        val resolved = runCatching {
            URI(base).resolve(URI(absolute.replace(" ", "%20"))).toString()
        }.getOrNull() ?: return null
        return resolved.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "ensp" to " ", "emsp" to " ", "thinsp" to " ",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "middot" to "·",
        "lsquo" to "'", "rsquo" to "'", "ldquo" to "\"", "rdquo" to "\"",
        "laquo" to "«", "raquo" to "»", "bull" to "•", "deg" to "°",
        "copy" to "(c)", "reg" to "(r)", "trade" to "(tm)", "times" to "×",
        "divide" to "÷", "plusmn" to "±", "euro" to "EUR", "pound" to "GBP",
        "yen" to "JPY", "sect" to "§", "para" to "¶", "dagger" to "†",
    )
}
