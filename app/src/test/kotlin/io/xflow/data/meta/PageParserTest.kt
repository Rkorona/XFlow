package io.xflow.data.meta

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析器的测试全部用真实世界的脏 HTML 形态：
 * 属性顺序乱、单引号、大写标签、实体转义、相对图片、没有 head。
 */
class PageParserTest {

    private val pageUrl = "https://blog.example.com/posts/2026/async-rust"

    @Test
    fun `open graph wins over title tag`() {
        val html = """
            <html><head>
              <title>Async Rust in practice - Example Blog</title>
              <meta property="og:title" content="Async Rust in practice" />
              <meta property="og:description" content="A practical tour of async runtimes." />
              <meta property="og:image" content="https://cdn.example.com/cover.png" />
              <meta property="og:site_name" content="Example Blog" />
            </head><body></body></html>
        """.trimIndent()

        val meta = PageParser.parse(html, pageUrl)
        assertEquals("Async Rust in practice", meta.title)
        assertEquals("A practical tour of async runtimes.", meta.description)
        assertEquals("https://cdn.example.com/cover.png", meta.image)
        assertEquals("Example Blog", meta.siteName)
    }

    @Test
    fun `twitter card is the fallback when open graph is missing`() {
        val html = """
            <head>
              <meta name="twitter:title" content="推特标题">
              <meta name="twitter:description" content="推特描述">
              <meta name="twitter:image" content="/img/tw.png">
            </head>
        """.trimIndent()

        val meta = PageParser.parse(html, pageUrl)
        assertEquals("推特标题", meta.title)
        assertEquals("推特描述", meta.description)
        assertEquals("https://blog.example.com/img/tw.png", meta.image)
    }

    @Test
    fun `plain title and description are the last resort`() {
        val html = """<html><head><title>  裸 HTML   标题  </title>
            <meta name="description" content="普通描述">
            </head></html>"""

        val meta = PageParser.parse(html, pageUrl)
        assertEquals("裸 HTML 标题", meta.title)
        assertEquals("普通描述", meta.description)
        assertNull(meta.image)
    }

    @Test
    fun `attribute order quotes and casing do not matter`() {
        val html = """
            <HEAD>
              <META CONTENT='大写内容' PROPERTY='og:title'>
              <meta content="no-quote-value" name=description>
            </HEAD>
        """.trimIndent()

        val meta = PageParser.parse(html, pageUrl)
        assertEquals("大写内容", meta.title)
        assertEquals("no-quote-value", meta.description)
    }

    @Test
    fun `html entities are decoded in titles and descriptions`() {
        val html = """
            <head>
              <meta property="og:title" content="A &amp; B &#8212; C &#x4E2D;&#25991;">
              <meta property="og:description" content="&quot;引号&quot; 和 &lt;标签&gt; &nbsp;空格">
            </head>
        """.trimIndent()

        val meta = PageParser.parse(html, pageUrl)
        assertEquals("A & B — C 中文", meta.title)
        assertEquals("\"引号\" 和 <标签> 空格", meta.description)
    }

    @Test
    fun `base href changes how relative images resolve`() {
        val html = """
            <head>
              <base href="https://cdn.example.com/assets/">
              <meta property="og:image" content="cover.png">
            </head>
        """.trimIndent()

        assertEquals(
            "https://cdn.example.com/assets/cover.png",
            PageParser.parse(html, pageUrl).image,
        )
    }

    @Test
    fun `protocol relative and data urls are handled`() {
        val html = """
            <head><meta property="og:image" content="//cdn.example.com/a.png"></head>
        """.trimIndent()
        assertEquals("https://cdn.example.com/a.png", PageParser.parse(html, pageUrl).image)

        val dataUri = """<head><meta property="og:image" content="data:image/png;base64,AAAA"></head>"""
        assertNull("data: URI 不该进收藏", PageParser.parse(dataUri, pageUrl).image)
    }

    @Test
    fun `apple touch icon is preferred over plain icon`() {
        val html = """
            <head>
              <link rel="icon" href="/favicon.ico">
              <link rel="apple-touch-icon" sizes="180x180" href="/apple-touch-icon.png">
            </head>
        """.trimIndent()

        assertEquals(
            "https://blog.example.com/apple-touch-icon.png",
            PageParser.parse(html, pageUrl).icon,
        )
    }

    @Test
    fun `missing head still scans the document`() {
        val html = """<meta property="og:title" content="无 head 页面">"""
        assertEquals("无 head 页面", PageParser.parse(html, pageUrl).title)
    }

    @Test
    fun `empty html yields empty metadata`() {
        val meta = PageParser.parse("", pageUrl)
        assertTrue(meta.isEmpty)
    }

    @Test
    fun `content after head is ignored`() {
        val html = """
            <head><title>真正的标题</title></head>
            <body><meta property="og:title" content="正文里的假标题"></body>
        """.trimIndent()
        assertEquals("真正的标题", PageParser.parse(html, pageUrl).title)
    }

    @Test
    fun `long descriptions are truncated`() {
        val long = "x".repeat(2000)
        val html = """<head><meta property="og:description" content="$long"></head>"""
        assertEquals(600, PageParser.parse(html, pageUrl).description?.length)
    }

    @Test
    fun `resolve follows rfc 3986 merge semantics`() {
        assertNull(PageParser.resolve(pageUrl, "javascript:void(0)"))
        assertNull(PageParser.resolve(pageUrl, "about:blank"))
        // base 被当成一个文档，所以它的最后一段会被相对引用替掉
        assertEquals(
            "https://blog.example.com/posts/2026/x.png",
            PageParser.resolve(pageUrl, "x.png"),
        )
        // base 以 / 结尾时保留整个目录
        assertEquals(
            "https://blog.example.com/posts/2026/x.png",
            PageParser.resolve("https://blog.example.com/posts/2026/", "x.png"),
        )
        // 绝对路径直接从域名开始
        assertEquals(
            "https://blog.example.com/a/x.png",
            PageParser.resolve(pageUrl, "/a/x.png"),
        )
    }

    @Test
    fun `entity decoder leaves unknown entities untouched`() {
        assertEquals("& unknownentity; ok", PageParser.decodeEntities("&amp; unknownentity; ok"))
        assertEquals("&bogus;", PageParser.decodeEntities("&bogus;"))
    }

    @Test
    fun `过长的摘要切在最后一个句末而不是硬切`() {
        val sentence = "这是一句话，用来把摘要撑到上限。"
        val text = sentence.repeat(80)   // 远超 600
        val clipped = clipExcerpt(text)
        assertTrue("长度不能超过上限", clipped.length <= EXCERPT_MAX)
        assertTrue("要以省略号收尾", clipped.endsWith("…"))
        assertTrue(
            "必须停在完整句子后：${clipped.takeLast(12)}",
            clipped.removeSuffix("…").endsWith("撑到上限。"),
        )
    }

    @Test
    fun `没有句号时退回空格`() {
        val text = ("word ".repeat(200)).trim()
        val clipped = clipExcerpt(text)
        assertTrue(clipped.length <= EXCERPT_MAX)
        assertTrue(clipped.endsWith("…"))
        assertTrue("不能把单词切一半", !clipped.removeSuffix("…").endsWith("wor"))
    }

    @Test
    fun `没有任何断点的超长串硬切`() {
        val clipped = clipExcerpt("x".repeat(2000))
        assertEquals(EXCERPT_MAX, clipped.length)
        assertTrue(clipped.endsWith("…"))
    }

    @Test
    fun `短文本和小数点不动`() {
        assertEquals("短摘要。", clipExcerpt("短摘要。"))
        // 句号后面紧跟数字不算句尾，否则 3.5 会被切开
        val decimal = "版本 " + "3.5 ".repeat(200)
        assertTrue(clipExcerpt(decimal).length <= EXCERPT_MAX)
    }
}
