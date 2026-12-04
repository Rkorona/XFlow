package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicatesTest {

    @Test
    fun `scheme www m and trailing slash group together`() {
        val a = Duplicates.key("https://example.com/post/")
        val b = Duplicates.key("http://www.example.com/post")
        val c = Duplicates.key("https://m.example.com/post")
        assertEquals(a, b)
        assertEquals(a, c)
    }

    @Test
    fun `amp variants group`() {
        val a = Duplicates.key("https://example.com/story")
        val b = Duplicates.key("https://example.com/story/amp")
        val c = Duplicates.key("https://example.com/story?amp=1")
        assertEquals(a, b)
        assertEquals(a, c)
    }

    @Test
    fun `youtube short and shorts normalize to watch url`() {
        val watch = Duplicates.key("https://www.youtube.com/watch?v=abc123")
        assertEquals(watch, Duplicates.key("https://youtu.be/abc123"))
        assertEquals(watch, Duplicates.key("https://youtube.com/shorts/abc123"))
    }

    @Test
    fun `twitter and x group`() {
        assertEquals(
            Duplicates.key("https://x.com/user/status/1"),
            Duplicates.key("https://twitter.com/user/status/1"),
        )
    }

    @Test
    fun `different paths or queries are not grouped`() {
        assertNotEquals(
            Duplicates.key("https://example.com/a"),
            Duplicates.key("https://example.com/b"),
        )
        assertNotEquals(
            Duplicates.key("https://example.com/a?x=1"),
            Duplicates.key("https://example.com/a?x=2"),
        )
    }

    @Test
    fun `find returns only groups with more than one live item`() {
        val one = item("aaaaaaaaaaaa", "https://example.com/a")
        val two = item("bbbbbbbbbbbb", "http://www.example.com/a")
        val unique = item("cccccccccccc", "https://example.com/b")
        val deleted = item("dddddddddddd", "https://example.com/a").copy(deleted = true)

        val groups = Duplicates.find(listOf(one, two, unique, deleted))
        assertEquals(1, groups.size)
        assertEquals(2, groups.single().items.size)
    }

    private fun item(id: String, url: String): Item = Item(
        id = id,
        url = url,
        canonicalUrl = Canonicalizer.canonicalize(url),
        title = "T",
        excerpt = null,
        cover = null,
        favicon = null,
        tags = emptyList(),
        collections = emptyList(),
        createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z",
        deleted = false,
        source = "test",
        device = "test",
        idAlgo = Canonicalizer.ID_ALGO,
    )
}
