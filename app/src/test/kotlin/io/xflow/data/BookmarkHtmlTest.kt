package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BookmarkHtmlTest {

    private val chromeExport = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <!-- This is an automatically generated file. -->
        <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
        <TITLE>Bookmarks</TITLE>
        <H1>Bookmarks</H1>
        <DL><p>
            <DT><H3>工作</H3>
            <DL><p>
                <DT><H3>前端</H3>
                <DL><p>
                    <DT><A HREF="https://developer.mozilla.org/" ADD_DATE="1700000000" TAGS="docs">MDN</A>
                </DL><p>
                <DT><A HREF="https://github.com/" ADD_DATE="1700000100">GitHub &amp; Git</A>
            </DL><p>
            <DT><A HREF="https://example.com?a=1&amp;b=2" ADD_DATE="1700000200">Example</A>
        </DL><p>
    """.trimIndent()

    @Test
    fun `parses nested folders into slash paths`() {
        val parsed = BookmarkHtml.parse(chromeExport)

        assertEquals(3, parsed.size)
        val mdn = parsed.first { it.url == "https://developer.mozilla.org/" }
        assertEquals("工作/前端", mdn.folderPath)
        assertEquals("MDN", mdn.title)
        assertEquals(listOf("docs"), mdn.tags)
        assertEquals(Instant.ofEpochSecond(1700000000), mdn.createdAt)

        // 内层的书签属于内层目录，外层的属于外层
        assertEquals("工作", parsed.first { it.url == "https://github.com/" }.folderPath)
        assertNull(parsed.first { it.url == "https://example.com?a=1&b=2" }.folderPath)
    }

    @Test
    fun `decodes html entities in titles and urls`() {
        val parsed = BookmarkHtml.parse(chromeExport)
        assertEquals("GitHub & Git", parsed.first { it.url == "https://github.com/" }.title)
        assertEquals("https://example.com?a=1&b=2", parsed.first { it.url.contains("example.com") }.url)
    }

    @Test
    fun `tolerates unclosed a tags and stray tags`() {
        val messy = "<DL><p><DT><A HREF=\"https://a.example/\" ADD_DATE=\"1\">A" +
            "<p><DT><A HREF=\"https://b.example/\">B</A></DL>"
        val parsed = BookmarkHtml.parse(messy)

        assertEquals(2, parsed.size)
        assertEquals(listOf("A", "B"), parsed.map { it.title })
    }

    @Test
    fun `round-trips items with folder hierarchy`() {
        val folder = Folder.create("工作/前端", createdAt = "2026-01-01T00:00:00Z")
        val root = Folder.create("工作", createdAt = "2026-01-01T00:00:00Z")
        val item = Item.create(
            url = "https://developer.mozilla.org/",
            title = "MDN",
            tags = listOf("docs"),
            collections = listOf("工作/前端"),
            source = "test",
            device = "test",
        ).copy(createdAt = "2026-01-02T03:04:05Z", updatedAt = "2026-01-02T03:04:05Z")

        val html = BookmarkHtml.serialize(listOf(item), listOf(root, folder))
        val parsed = BookmarkHtml.parse(html)

        assertEquals(1, parsed.size)
        assertEquals("工作/前端", parsed[0].folderPath)
        assertEquals("MDN", parsed[0].title)
        assertEquals(listOf("docs"), parsed[0].tags)
        assertEquals(Instant.ofEpochSecond(1767323045), parsed[0].createdAt)
    }

    @Test
    fun `serializes legacy flat collections as top level folders`() {
        // collections 是字符串数组，历史数据可能是没有 Folder 实体的扁平集合
        val item = Item.create(
            url = "https://example.com/x",
            title = "X",
            collections = listOf("engineering"),
            source = "test",
            device = "test",
        )
        val html = BookmarkHtml.serialize(listOf(item), emptyList())
        val parsed = BookmarkHtml.parse(html)

        assertEquals("engineering", parsed[0].folderPath)
        assertTrue(html.contains("<DT><H3>engineering</H3>"))
    }

    @Test
    fun `escapes special characters in output`() {
        val item = Item.create(
            url = "https://example.com/a?x=1&y=<2>",
            title = "A & B \"quoted\"",
            source = "test",
            device = "test",
        )
        val html = BookmarkHtml.serialize(listOf(item), emptyList())

        assertFalse(html.contains("y=<2>"))
        assertTrue(html.contains("y=&lt;2&gt;"))
        assertEquals("A & B \"quoted\"", BookmarkHtml.parse(html)[0].title)
    }
}
