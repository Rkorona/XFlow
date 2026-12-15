package io.xflow.data.meta

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.nio.charset.Charset

/**
 * 抓取层的测试重点不是"能抓到"，而是四个真实会出事的边界：
 * 编码、体积、重定向后的相对链接、非 HTML。
 */
class PageFetcherTest {

    private lateinit var server: MockWebServer
    private lateinit var fetcher: PageFetcher

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        // MockWebServer 跑在 localhost，必须关掉内网护栏
        fetcher = PageFetcher(blockPrivateHosts = false)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun html(body: String, contentType: String = "text/html; charset=utf-8"): MockResponse =
        MockResponse().setHeader("Content-Type", contentType).setBody(body)

    @Test
    fun `parses open graph tags from a normal page`() {
        server.enqueue(
            html(
                """
                <html><head>
                  <title>Fallback</title>
                  <meta property="og:title" content="真正的标题">
                  <meta property="og:description" content="真正的描述">
                  <meta property="og:image" content="/og.png">
                </head><body></body></html>
                """.trimIndent(),
            ),
        )

        val fetched = fetcher.fetch(server.url("/post").toString())
        assertEquals("真正的标题", fetched.meta.title)
        assertEquals("真正的描述", fetched.meta.description)
        assertEquals(server.url("/og.png").toString(), fetched.meta.image)
        assertEquals(server.url("/post").toString(), fetched.finalUrl)
    }

    @Test
    fun `decodes GBK pages when the header declares the charset`() {
        // 中文站大量还是 GBK，按 UTF-8 硬解会得到一屏乱码
        val gbk = Charset.forName("GBK")
        val bytes = """
            <html><head>
              <title>中文标题</title>
              <meta property="og:description" content="中文描述，含标点。">
            </head></html>
        """.trimIndent().toByteArray(gbk)

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html; charset=gbk")
                .setBody(Buffer().write(bytes)),
        )

        val fetched = fetcher.fetch(server.url("/gbk").toString())
        assertEquals("中文标题", fetched.meta.title)
        assertEquals("中文描述，含标点。", fetched.meta.description)
    }

    @Test
    fun `sniffs charset from meta when the header omits it`() {
        val gbk = Charset.forName("GBK")
        val bytes = """
            <html><head><meta charset="gbk"><title>嗅探出来的标题</title></head></html>
        """.trimIndent().toByteArray(gbk)

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html")
                .setBody(Buffer().write(bytes)),
        )

        assertEquals("嗅探出来的标题", fetcher.fetch(server.url("/sniff").toString()).meta.title)
    }

    @Test
    fun `body is truncated at 512KB`() {
        val big = "<html><head><title>大页面</title></head><body>" +
            "a".repeat(1024 * 1024) + "</body></html>"
        server.enqueue(html(big))

        val fetched = fetcher.fetch(server.url("/big").toString())
        assertEquals(512 * 1024, fetched.bytesRead)
        assertEquals("大页面", fetched.meta.title)
    }

    @Test
    fun `relative images resolve against the redirect target not the original url`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/final/page")),
        )
        server.enqueue(html("""<head><meta property="og:image" content="/img/cover.png"></head>"""))

        val fetched = fetcher.fetch(server.url("/start").toString())
        assertEquals(server.url("/final/page").toString(), fetched.finalUrl)
        assertEquals(server.url("/img/cover.png").toString(), fetched.meta.image)
    }

    @Test
    fun `non html content types are rejected`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/pdf")
                .setBody("%PDF-1.4"),
        )
        try {
            fetcher.fetch(server.url("/doc.pdf").toString())
            fail("PDF 应该被拒绝")
        } catch (e: PageFetcher.UnsupportedPageException) {
            assertTrue(e.message!!.contains("不是 HTML"))
        }
    }

    @Test
    fun `http errors surface as unsupported`() {
        server.enqueue(MockResponse().setResponseCode(404))
        try {
            fetcher.fetch(server.url("/missing").toString())
            fail("404 应该被拒绝")
        } catch (e: PageFetcher.UnsupportedPageException) {
            assertTrue(e.message!!.contains("404"))
        }
    }

    @Test
    fun `empty body is rejected`() {
        server.enqueue(html(""))
        try {
            fetcher.fetch(server.url("/empty").toString())
            fail("空页面应该被拒绝")
        } catch (e: PageFetcher.UnsupportedPageException) {
            assertTrue(e.message!!.contains("空"))
        }
    }

    @Test
    fun `missing content type still parses html`() {
        server.enqueue(MockResponse().setBody("""<head><title>无 Content-Type</title></head>"""))
        assertEquals("无 Content-Type", fetcher.fetch(server.url("/raw").toString()).meta.title)
    }

    @Test
    fun `private hosts are blocked by default`() {
        val guarded = PageFetcher()
        try {
            guarded.fetch("http://127.0.0.1:8080/admin")
            fail("localhost 应该被拒绝")
        } catch (e: PageFetcher.UnsupportedPageException) {
            assertTrue(e.message!!.contains("内网"))
        }
        assertEquals(0, server.requestCount)
        // 缩写 IPv4 也不能绕过（inet_aton: 127.1 = 127.0.0.1，10.1 = 10.0.0.1）
        for (url in listOf("http://127.1:8080/a", "http://10.1:8080/a", "http://192.168.1:8080/a")) {
            try {
                guarded.fetch(url)
                fail("缩写内网地址应该被拒绝：$url")
            } catch (e: PageFetcher.UnsupportedPageException) {
                assertTrue(e.message!!.contains("内网"))
            }
        }
    }

    @Test
    fun `non http schemes are rejected`() {
        try {
            fetcher.fetch("ftp://example.com/a")
            fail("ftp 应该被拒绝")
        } catch (e: PageFetcher.UnsupportedPageException) {
            assertTrue(e.message!!.contains("http"))
        }
    }

    @Test
    fun `page without any metadata yields empty result`() {
        server.enqueue(html("<html><head></head><body>nothing</body></html>"))
        val fetched = fetcher.fetch(server.url("/bare").toString())
        assertTrue(fetched.meta.isEmpty)
        assertNull(fetched.meta.title)
    }
}
