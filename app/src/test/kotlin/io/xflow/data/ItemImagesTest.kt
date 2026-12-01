package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * "该显示哪张图" 的判断全在 UI 之外，所以能直接测 ——
 * 这类逻辑的 bug 都是空串、协议相对 URL、没有点的主机名这些边界。
 */
class ItemImagesTest {

    private fun item(
        url: String = "https://blog.example.com/2026/01/post",
        title: String? = null,
        favicon: String? = null,
        cover: String? = null,
    ): Item = Item.create(
        url = url,
        title = title,
        source = "test",
        device = "test",
    ).copy(favicon = favicon, cover = cover)

    @Test
    fun `uses the extracted favicon when present`() {
        assertEquals(
            "https://cdn.example.com/icon.png",
            ItemImages.faviconUrl(item(favicon = "https://cdn.example.com/icon.png")),
        )
    }

    @Test
    fun `normalises protocol relative favicons`() {
        assertEquals(
            "https://cdn.example.com/icon.png",
            ItemImages.faviconUrl(item(favicon = "//cdn.example.com/icon.png")),
        )
    }

    @Test
    fun `falls back to host slash favicon dot ico`() {
        assertEquals(
            "https://blog.example.com/favicon.ico",
            ItemImages.faviconUrl(item()),
        )
    }

    @Test
    fun `rejects unusable favicon values and falls back`() {
        // data: URI 或写坏的相对路径都不该直接交给图片加载器
        assertEquals(
            "https://blog.example.com/favicon.ico",
            ItemImages.faviconUrl(item(favicon = "data:image/png;base64,AAA")),
        )
        assertEquals(
            "https://blog.example.com/favicon.ico",
            ItemImages.faviconUrl(item(favicon = "   ")),
        )
    }

    @Test
    fun `no favicon for hosts without a dot`() {
        assertNull("localhost 猜 /favicon.ico 没意义", ItemImages.faviconUrl(item(url = "http://localhost:8080/x")))
        assertNull(ItemImages.faviconUrl(item(url = "https://intranet/board")))
    }

    @Test
    fun `cover only accepts absolute http urls`() {
        assertEquals("https://cdn.example.com/c.png", ItemImages.coverUrl(item(cover = "https://cdn.example.com/c.png")))
        assertNull(ItemImages.coverUrl(item(cover = "/relative/c.png")))
        assertNull(ItemImages.coverUrl(item(cover = "  ")))
        assertNull(ItemImages.coverUrl(item()))
    }

    @Test
    fun `initials use the first letter of the title`() {
        assertEquals("R", ItemImages.initials(item(title = "rust async")))
        assertEquals("R", ItemImages.initials(item(title = "  Rust  ")))
    }

    @Test
    fun `initials keep cjk characters as is`() {
        assertEquals("阮", ItemImages.initials(item(title = "阮一峰的网络日志")))
        assertEquals("中", ItemImages.initials(item(title = "中文标题")))
    }

    @Test
    fun `initials fall back to the host`() {
        assertEquals("B", ItemImages.initials(item()))
    }

    @Test
    fun `initials fall back to a question mark`() {
        assertEquals("?", ItemImages.initials(item(url = "https://x.com/a").copy(url = "", title = null)))
    }
}
