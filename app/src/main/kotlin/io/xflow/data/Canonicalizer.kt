package io.xflow.data

import java.net.IDN
import java.security.MessageDigest

/**
 * canonicalize v1 —— ADR 0002 / D3。
 *
 * ⚠️ 规则一旦上线就冻结。改动会让同一 URL 产生新 ID，导致重复条目。
 * 需要改时必须把 [ID_ALGO] 递增并写一次性迁移。
 *
 * 参考实现与测试向量：`docs/spec/canonicalize-v1.json` / `tools/gen_spec.py`。
 * 三端（桌面扩展、移动扩展、APK）必须对同一组向量得出相同结果。
 */
object Canonicalizer {

    const val ID_ALGO = 1

    private val SCHEME_AUTHORITY = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*)://")

    private val TRACKING_EXACT = setOf(
        "fbclid", "gclid", "msclkid", "yclid", "mc_cid", "mc_eid", "igshid",
        "spm", "from", "share_source", "ref", "ref_src", "__twitter_impression",
    )

    /**
     * 把用户手工输入的常见写法修成正常 URL，再交给 [canonicalize]。
     *
     * 只修输入层，不改已有条目的 canonical 规则（ADR 0002 / D3 冻结）：
     *  - `https:/github.com` / `https:github.com` → `https://github.com`
     *  - `//github.com` → `https://github.com`
     *  - `github.com` / `www.github.com` → `https://github.com`
     *
     * 尾部 `/` 不是必须的；`https://github.com` 与 `https://github.com/` 等价。
     */
    fun normalizeInput(raw: String): String {
        var value = raw.trim()
        if (value.startsWith("//")) return "https:$value"

        val scheme = Regex("^(https?):", RegexOption.IGNORE_CASE).find(value)
        if (scheme != null) {
            val after = value.substring(scheme.range.last + 1)
            if (after.startsWith("//")) return value
            val rest = after.trimStart('/')
            if (rest.isEmpty()) return value
            return "${scheme.groupValues[1]}://$rest"
        }

        // 裸域名（必须含点，且不能是 mailto: / user@host 这类非 http 输入）。
        if (value.contains('.') && !value.contains("://") &&
            !value.contains(':') && !value.contains('@')
        ) {
            return "https://$value"
        }
        return value
    }

    /**
     * 归一化 URL。抛 [IllegalArgumentException] 表示输入不是绝对 URL。
     */
    fun canonicalize(raw: String): String {
        val url = raw.trim()
        val schemeMatch = SCHEME_AUTHORITY.find(url)
            ?: throw IllegalArgumentException(
                "网址格式不对：需要以 http:// 或 https:// 开头（例如 https://github.com）",
            )
        val scheme = schemeMatch.groupValues[1].lowercase()
        var rest = url.substring(schemeMatch.range.last + 1)

        // 切开 authority / path / query / fragment
        val sepAt = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority: String
        if (sepAt >= 0) {
            authority = rest.substring(0, sepAt)
            rest = rest.substring(sepAt)
        } else {
            authority = rest
            rest = ""
        }

        // 规则 2：丢 fragment
        rest = rest.substringBefore('#')

        val (pathRaw, queryRaw) = rest.split('?', limit = 2).let {
            it[0] to it.getOrElse(1) { "" }
        }

        // 规则 1：host 小写 + IDNA
        val at = authority.lastIndexOf('@')
        val userinfo = if (at >= 0) authority.substring(0, at) else ""
        val hostPort = if (at >= 0) authority.substring(at + 1) else authority

        var host = hostPort
        var port: String? = null
        if (host.startsWith("[")) {                       // IPv6
            val close = host.indexOf(']')
            if (close >= 0 && host.getOrNull(close + 1) == ':') {
                port = host.substring(close + 2)
                host = host.substring(0, close + 1)
            }
        } else {
            val colon = host.lastIndexOf(':')
            if (colon >= 0) {
                port = host.substring(colon + 1)
                host = host.substring(0, colon)
            }
        }
        if (host.any { it.code > 127 }) host = IDN.toASCII(host)
        host = host.lowercase()

        // 规则 5：默认端口
        if ((scheme == "http" && port == "80") || (scheme == "https" && port == "443")) {
            port = null
        }

        // 规则 6/7：path
        var path = decodeUnreserved(pathRaw)
        if (path.isEmpty()) path = "/"
        if (path.length > 1 && path.endsWith("/")) path = path.trimEnd('/').ifEmpty { "/" }

        // 规则 3/4：去追踪参数、去重、排序、丢空 query
        val pairs = ArrayList<Triple<String, String, String>>()
        val seen = HashSet<Pair<String, String>>()
        if (queryRaw.isNotEmpty()) {
            for (part in queryRaw.split('&')) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                val key = decodeUnreserved(if (eq >= 0) part.substring(0, eq) else part)
                val value = if (eq >= 0) decodeUnreserved(part.substring(eq + 1)) else ""
                val eqStr = if (eq >= 0) "=" else ""
                if (isTracking(key)) continue
                if (!seen.add(key to value)) continue
                pairs.add(Triple(key, value, eqStr))
            }
            pairs.sortWith(compareBy({ it.first }, { it.second }))
        }
        val query = pairs.joinToString("&") { (k, v, eq) -> "$k$eq$v" }

        val netloc = buildString {
            if (userinfo.isNotEmpty()) append(userinfo).append('@')
            append(host)
            if (port != null) append(':').append(port)
        }

        return buildString {
            append(scheme).append("://").append(netloc).append(path)
            if (query.isNotEmpty()) append('?').append(query)
        }
    }

    /** `id = lowercase(hex(sha256(canonical_url)))[0:12]` */
    fun itemId(canonicalUrl: String): String = sha256Hex(canonicalUrl).take(12)

    /** 便利方法：直接从原始 URL 得到条目 ID。 */
    fun idOf(rawUrl: String): String = itemId(canonicalize(rawUrl))

    /** 分片目录：`items/3f/3fa8c1d2e4b5.json` */
    fun repoPathFor(id: String): String = "items/${id.take(2)}/$id.json"

    private fun isTracking(key: String): Boolean {
        val k = key.lowercase()
        return k.startsWith("utm_") || k in TRACKING_EXACT
    }

    private fun isUnreserved(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' ||
            c == '-' || c == '.' || c == '_' || c == '~'

    private fun isHex2(s: String, i: Int): Boolean =
        i + 2 < s.length && s[i + 1].isHexDigit() && s[i + 2].isHexDigit()

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** 规则 7：只解码 unreserved，保留 `%2F` 等保留字符的编码。 */
    private fun decodeUnreserved(s: String): String {
        if ('%' !in s) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '%' && isHex2(s, i)) {
                val code = s.substring(i + 1, i + 3).toInt(16)
                val ch = code.toChar()
                if (isUnreserved(ch)) {
                    sb.append(ch)
                } else {
                    sb.append('%').append(s.substring(i + 1, i + 3).uppercase())
                }
                i += 3
            } else {
                sb.append(s[i])
                i++
            }
        }
        return sb.toString()
    }

    private fun sha256Hex(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}
