package io.xflow.ui

import io.xflow.data.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索操作符只做最小集合；这里守住 token 边界，避免 `c#` 之类被误判。 */
class SearchQueryTest {

    @Test
    fun `纯文本保持原样`() {
        val q = SearchQuery.parse("rust async")
        assertEquals("rust async", q.text)
        assertTrue(q.isEmpty.not())
        assertNull(q.tag)
        assertNull(q.folder)
        assertNull(q.site)
    }

    @Test
    fun `标签和剩余文本分开`() {
        val q = SearchQuery.parse("#前端 性能")
        assertEquals("前端", q.tag)
        assertEquals("性能", q.text)
    }

    @Test
    fun `收藏夹路径保留层级`() {
        val q = SearchQuery.parse("folder:工作/前端")
        assertEquals("工作/前端", q.folder)
        assertEquals("", q.text)
    }

    @Test
    fun `site 去掉协议和路径并小写`() {
        val q = SearchQuery.parse("site:https://Github.com/explore")
        assertEquals("github.com", q.site)
    }

    @Test
    fun `未打标签`() {
        val q = SearchQuery.parse("is:untagged")
        assertTrue(q.untagged)
        assertEquals("", q.text)
    }

    @Test
    fun `未分类`() {
        val q = SearchQuery.parse("$UNFILED_QUERY  #旧")
        assertTrue(q.unfiled)
        assertFalse("不能和 is:untagged 搞混", q.untagged)
        assertEquals("旧", q.tag)
        assertFalse(q.isEmpty)
        assertTrue("别名 is:nofolder 同样有效", SearchQuery.parse("is:nofolder").unfiled)
    }

    @Test
    fun `未知操作符按普通文本处理`() {
        val q = SearchQuery.parse("is:unknown c#")
        assertEquals("is:unknown c#", q.text)
        assertFalse(q.untagged)
    }

    @Test
    fun `收藏夹内页过滤覆盖标题标签和收藏夹`() {
        val item = Item(
            id = "aaaaaaaaaaaa",
            url = "https://example.com/rust",
            canonicalUrl = "https://example.com/rust",
            title = "Rust Async",
            excerpt = "tokio runtime",
            cover = null,
            favicon = null,
            tags = listOf("并发"),
            collections = listOf("工作/后端"),
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
            deleted = false,
            source = "test",
            device = "test",
            idAlgo = 1,
        )
        assertTrue(item.matchesQuery("rust"))
        assertTrue(item.matchesQuery("RUST"))
        assertTrue(item.matchesQuery("并发"))
        assertTrue(item.matchesQuery("后端"))
        assertTrue(item.matchesQuery("example.com"))
        assertTrue(item.matchesQuery("  "))
        assertFalse(item.matchesQuery("golang"))
    }

    @Test
    fun `状态操作符`() {
        assertTrue(SearchQuery.parse("is:favorite").favorite)
        assertTrue(SearchQuery.parse("is:starred").favorite)
        assertEquals(false, SearchQuery.parse("is:unread").readState)
        assertEquals(true, SearchQuery.parse("is:read").readState)
        assertTrue(SearchQuery.parse("is:highlighted").highlighted)
        assertTrue(SearchQuery.parse("is:broken").broken)
    }

    @Test
    fun `toggle 查询 token 保留文本并去重`() {
        assertEquals("rust is:favorite", toggleQueryToken("rust", "is:favorite"))
        assertEquals("rust", toggleQueryToken("rust is:favorite", "is:favorite"))
        assertEquals("is:unread is:favorite", toggleQueryToken("is:unread", "is:favorite"))
    }

    @Test
    fun `空查询`() {
        assertTrue(SearchQuery.parse("   ").isEmpty)
        assertTrue(SearchQuery.parse(null).isEmpty)
    }
}
