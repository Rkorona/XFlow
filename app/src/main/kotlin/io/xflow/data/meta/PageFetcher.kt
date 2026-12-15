package io.xflow.data.meta

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.BufferedSource
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * 抓一个页面的元数据。纯 JVM（只依赖 OkHttp/Okio），所以能直接单测。
 *
 * 三个真实世界的坑：
 *  1. **编码** —— 中文站大量是 GBK/GB18030。按 UTF-8 硬解会得到一屏乱码标题，
 *     所以先看 `Content-Type` 的 charset，再看 `<meta charset>`，最后才回落 UTF-8。
 *  2. **体积** —— 页面可能有几十 MB。只读前 512KB 就够 head 用，超了就截断。
 *  3. **相对链接** —— `og:image` 常写成 `/img/a.png`，必须按**最终 URL**
 *     （跟随重定向之后）解析，否则图片地址会错。
 */
class PageFetcher(
    private val http: OkHttpClient = defaultHttp(),
    /** 单测里 MockWebServer 跑在 localhost，需要关掉内网护栏。 */
    private val blockPrivateHosts: Boolean = true,
) {

    /**
     * 拦截器把内网护栏加到每一条实际发出的请求上，包括重定向后的目标；
     * 只在入口检查一次的话，公网地址 302 到 127.0.0.1 就绕过去了。
     */
    private val client: OkHttpClient by lazy {
        if (!blockPrivateHosts) {
            http
        } else {
            // network interceptor 会为每个实际发出的请求（包括重定向目标）都跑一次；
            // application interceptor 只在原始请求上跑，会被 302 绕过。
            http.newBuilder().addNetworkInterceptor { chain ->
                requirePublicHost(chain.request().url.host)
                chain.proceed(chain.request())
            }.build()
        }
    }

    class UnsupportedPageException(message: String) : Exception(message)

    data class Fetched(
        val finalUrl: String,
        val meta: PageMeta,
        val bytesRead: Int,
    )

    fun fetch(url: String): Fetched {
        val httpUrl = url.trim().toHttpUrlOrNull()
            ?: throw UnsupportedPageException("不是有效的 http(s) 链接")
        if (blockPrivateHosts) requirePublicHost(httpUrl.host)

        val request = Request.Builder()
            .url(httpUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw UnsupportedPageException("HTTP ${response.code}")
            }
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.isNotEmpty() && !isHtml(contentType)) {
                throw UnsupportedPageException("不是 HTML：${contentType.substringBefore(';')}")
            }

            val bytes = readLimited(response.body.source())
            if (bytes.isEmpty()) throw UnsupportedPageException("页面是空的")

            val html = String(bytes, charsetOf(contentType, bytes))
            val finalUrl = response.request.url.toString()
            return Fetched(
                finalUrl = finalUrl,
                meta = PageParser.parse(html, finalUrl),
                bytesRead = bytes.size,
            )
        }
    }

    // ---------------------------------------------------------------- 内部

    private fun readLimited(source: BufferedSource): ByteArray {
        val buffer = Buffer()
        var total = 0L
        while (total < MAX_BYTES) {
            val read = source.read(buffer, minOf(CHUNK, MAX_BYTES - total))
            if (read == -1L) break
            total += read
        }
        return buffer.readByteArray()
    }

    private fun charsetOf(contentType: String, bytes: ByteArray): Charset =
        charsetFromHeader(contentType)
            ?: charsetFromMeta(bytes)
            ?: Charsets.UTF_8

    private fun charsetFromHeader(contentType: String): Charset? =
        CHARSET_PARAM.find(contentType)?.groupValues?.get(1)?.let(::safeCharset)

    /** 从前面 4KB 的字节里嗅 `<meta charset>` —— GBK 页面只能靠这个发现。 */
    private fun charsetFromMeta(bytes: ByteArray): Charset? {
        val head = String(bytes, 0, minOf(bytes.size, SNIFF_BYTES), Charsets.ISO_8859_1)
        return CHARSET_PARAM.find(head)?.groupValues?.get(1)?.let(::safeCharset)
    }

    private fun safeCharset(name: String): Charset? {
        val normalized = when (name.lowercase()) {
            // GB18030 是 GBK/GB2312 的超集，用它解码不会丢字
            "gb2312", "gbk", "gb18030", "x-gbk" -> "GB18030"
            "utf8", "utf-8" -> "UTF-8"
            else -> name
        }
        val charset = runCatching { Charset.forName(normalized) }.getOrNull() ?: return null
        // 排除 UTF-16/32 这类会让空真彻底跑偏的编码
        val name2 = charset.name()
        return charset.takeIf { !name2.startsWith("UTF-16") && !name2.startsWith("UTF-32") }
    }

    private fun isHtml(contentType: String): Boolean {
        val mime = contentType.substringBefore(';').trim().lowercase()
        return mime == "text/html" ||
            mime == "application/xhtml+xml" ||
            mime == "application/xhtml" ||
            mime.startsWith("text/html")
    }

    /**
     * 只抓公网地址。个人工具里这一步不是安全边界（URL 都是用户自己加的），
     * 但能挡住把 `localhost` / 内网地址误存进来之后去请求自己内网的情况。
     */
    private fun requirePublicHost(host: String) {
        val h = host.lowercase().removeSurrounding("[", "]")
        // inet_aton 支持缩写形式（127.1 / 10.1 / 192.168.1），只看分段数 == 4 会放过它们。
        val parts = h.split('.')
        val numeric = parts.takeIf {
            it.isNotEmpty() && it.size <= 4 &&
                it.all { p -> p.isNotEmpty() && p.all(Char::isDigit) && p.toIntOrNull() in 0..255 }
        }?.map { it.toInt() }
        val second = numeric?.getOrNull(1) ?: 0
        val ipv4Blocked = numeric != null && when (numeric[0]) {
            0, 10, 127 -> true
            100 -> second in 64..127       // CGNAT 100.64.0.0/10
            169 -> second == 254
            172 -> second in 16..31
            192 -> second == 168
            198 -> second in 18..19       // 基准测试网段 198.18.0.0/15
            else -> false
        }
        val isIpv6 = ':' in h
        val ipv6Blocked = isIpv6 && (
            h == "::1" || h == "::" || h.startsWith("fc") || h.startsWith("fd") ||
                h.startsWith("fe80:") || h.startsWith("::ffff:127.") ||
                h.startsWith("::ffff:10.") || h.startsWith("::ffff:192.168.")
            )
        val blocked = h == "localhost" || h.endsWith(".local") || ipv4Blocked || ipv6Blocked
        if (blocked) throw UnsupportedPageException("不抓内网地址：$host")
    }

    companion object {
        private const val MAX_BYTES = 512 * 1024L
        private const val CHUNK = 16 * 1024L
        private const val SNIFF_BYTES = 4096

        private val CHARSET_PARAM = Regex(
            """charset\s*=\s*["']?([A-Za-z0-9_\-]+)""",
            RegexOption.IGNORE_CASE,
        )

        // 一些站会给不认识的 UA 返回"需要 JS"的空壳，所以用浏览器 UA。
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/125.0.0.0 Mobile Safari/537.36 XFlow/1.0"

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
