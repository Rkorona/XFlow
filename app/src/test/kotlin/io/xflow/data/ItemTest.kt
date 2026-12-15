package io.xflow.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemTest {

    private fun sample(): Item = Item.create(
        url = "https://example.com/post?utm_source=x",
        title = "标题",
        excerpt = "描述",
        tags = listOf("rust", "async"),
        collections = listOf("engineering"),
        source = "test",
        device = "test-device",
    ).copy(cover = "https://cdn.example.com/c.png", favicon = "https://cdn.example.com/f.png")

    @Test
    fun `deleted item is serialised as a minimal tombstone`() {
        val deleted = sample().withEdits(deleted = true)
        val json = JSONObject(deleted.toJson())

        assertTrue(json.getBoolean("deleted"))
        assertEquals(deleted.id, json.getString("id"))
        assertEquals(deleted.canonicalUrl, json.getString("canonical_url"))
        assertEquals(Canonicalizer.ID_ALGO, json.getInt("id_algo"))
        assertEquals(SYNC_SCHEMA, json.getInt("schema"))

        // 墓碑里不应该留下任何书签内容 —— 否则翻仓库时死条目看着还像活的
        for (key in listOf("title", "excerpt", "cover", "favicon", "tags", "collections", "url", "source")) {
            assertFalse("墓碑不该包含 $key", json.has(key))
        }
    }

    @Test
    fun `local storage and backup keep tombstone content when asked`() {
        val deleted = sample().copy(deleted = true, title = "保留标题", tags = listOf("t"))
        val full = JSONObject(deleted.toJson(keepDeletedContent = true))
        assertTrue(full.getBoolean("deleted"))
        assertEquals("保留标题", full.getString("title"))
        assertEquals(1, full.getJSONArray("tags").length())
        // 默认（仓库同步）仍然是墓碑
        assertFalse(JSONObject(deleted.toJson()).has("title"))
    }

    @Test
    fun `tombstone is much smaller than a live item`() {
        val live = sample().toJson()
        val tombstone = sample().withEdits(deleted = true).toJson()
        assertTrue(
            "墓碑应当明显更小：live=${live.length} tombstone=${tombstone.length}",
            tombstone.length < live.length / 2,
        )
    }

    @Test
    fun `live item serialises source not the raw json`() {
        val json = JSONObject(sample().toJson())
        assertEquals("test", json.getString("source"))
        assertFalse("source 不能是整段 raw JSON", json.getString("source").startsWith("{"))
    }

    @Test
    fun `toJson never writes an oversized source value`() {
        val item = sample().copy(source = "x".repeat(10_000))
        val json = JSONObject(item.toJson())
        assertEquals("legacy", json.getString("source"))
        assertTrue(json.toString().length < 5_000)
    }

    @Test
    fun `toJson replaces an oversized source inside raw instead of copying it`() {
        val hugeRaw = JSONObject()
            .put("id", "aaaaaaaaaaaa")
            .put("url", "https://example.com/a")
            .put("source", "x".repeat(1_000_000))
            .toString()
        val item = sample().copy(id = "aaaaaaaaaaaa", rawJson = hugeRaw, source = "test")
        assertTrue(item.toJson().length < 10_000)
    }

    @Test
    fun `fromJson repairs a source field that contains a nested json object`() {
        val raw = """
            {
              "schema": 1,
              "id": "2dce0a4c5044",
              "url": "https://example.com/a",
              "canonical_url": "https://example.com/a",
              "source": "{\"nested\":true}",
              "created_at": "2026-01-01T00:00:00Z",
              "updated_at": "2026-01-01T00:00:00Z"
            }
        """.trimIndent()

        val parsed = Item.fromJson(raw)
        assertEquals("legacy", parsed.source)
        assertTrue(parsed.sourceRepaired)
        assertFalse(parsed.rawJson.contains("nested"))
        assertEquals("legacy", JSONObject(parsed.toJson()).getString("source"))
    }

    @Test
    fun `live item keeps every field`() {
        val json = JSONObject(sample().toJson())
        assertFalse(json.getBoolean("deleted"))
        assertEquals("标题", json.getString("title"))
        assertEquals("描述", json.getString("excerpt"))
        assertEquals("https://cdn.example.com/c.png", json.getString("cover"))
        assertEquals(2, json.getJSONArray("tags").length())
        assertTrue(json.has("url"))
    }

    @Test
    fun `tombstone round trips through fromJson`() {
        val deleted = sample().withEdits(deleted = true)
        val parsed = Item.fromJson(deleted.toJson())

        assertEquals(deleted.id, parsed.id)
        assertTrue(parsed.deleted)
        assertEquals("url 应当回落到 canonical_url", deleted.canonicalUrl, parsed.url)
        assertNull(parsed.title)
        assertEquals(deleted.updatedAt, parsed.updatedAt)
    }

    @Test
    fun `unknown fields written by other clients survive an edit`() {
        val remote = """
            {
              "schema": 1,
              "id": "2dce0a4c5044",
              "id_algo": 1,
              "url": "https://example.com/a",
              "canonical_url": "https://example.com/a",
              "created_at": "2026-01-01T00:00:00Z",
              "updated_at": "2026-01-01T00:00:00Z",
              "extra": { "highlight": "选中的那句话", "scroll": 0.4 },
              "future_field": 42
            }
        """.trimIndent()

        val parsed = Item.fromJson(remote)
        val json = JSONObject(parsed.withEdits(title = "新标题").toJson())

        assertEquals("选中的那句话", json.getJSONObject("extra").getString("highlight"))
        assertEquals(42, json.getInt("future_field"))
        assertEquals("新标题", json.getString("title"))
    }

    @Test
    fun `legacy extra highlight becomes a state highlight but stays in extra`() {
        val raw = """
            {
              "schema": 1,
              "id": "2dce0a4c5044",
              "url": "https://example.com/a",
              "canonical_url": "https://example.com/a",
              "created_at": "2026-01-01T00:00:00Z",
              "updated_at": "2026-01-02T00:00:00Z",
              "device": "ext-chrome",
              "extra": { "highlight": "选中的那句话" }
            }
        """.trimIndent()

        val parsed = Item.fromJson(raw)
        assertEquals(1, parsed.state.highlights.size)
        assertEquals("选中的那句话", parsed.state.highlights.first().quote)

        val json = JSONObject(parsed.toJson())
        assertTrue(json.getJSONObject("extra").getString("highlight").isNotEmpty())
        assertEquals(1, json.getJSONObject("state").getJSONArray("highlights").length())
    }

    @Test
    fun `withEdits bumps updatedAt but keeps createdAt`() {
        val item = sample()
        Thread.sleep(1100) // updatedAt 是秒级精度
        val edited = item.withEdits(title = "改过的标题")
        assertEquals(item.createdAt, edited.createdAt)
        assertTrue(edited.updatedAt > item.updatedAt)
        assertEquals("改过的标题", edited.title)
    }

    @Test
    fun `item without raw json falls back to the stored raw when serialising`() {
        // 列表查询为了省内存不读 raw 列，这些 Item 的 rawJson 是空串。
        // 写回时必须用库里那份原始 JSON 兑底，否则扩展端写的未知字段就没了。
        val fromDb = """
            {
              "schema": 1,
              "id": "2dce0a4c5044",
              "url": "https://example.com/a",
              "extra": { "highlight": "选中的那句话" },
              "future_field": 42
            }
        """.trimIndent()
        val listed = Item.fromJson(fromDb).copy(rawJson = "")
        assertFalse(listed.hasRawJson)

        val json = JSONObject(listed.withEdits(title = "新标题").toJson(fromDb))
        assertEquals("选中的那句话", json.getJSONObject("extra").getString("highlight"))
        assertEquals(42, json.getInt("future_field"))
        assertEquals("新标题", json.getString("title"))
    }

    @Test
    fun `empty raw and empty base still produce a valid payload`() {
        val json = JSONObject(sample().copy(rawJson = "").toJson(null))
        assertEquals(1, json.getInt("schema"))
        assertEquals(sample().id, json.getString("id"))
    }

    // ---------------------------------------------------------------- 标签批量操作

    @Test
    fun `rename replaces the tag and bumps updated_at`() {
        val item = sample()
        // 时间戳是秒精度，所以显式给一个更晚的时刻，别依赖"测试跑在同一秒里"
        val later = java.time.Instant.parse("2099-01-01T00:00:00Z")
        val renamed = item.withTagReplaced("rust", "Rust", now = later)!!

        assertEquals(listOf("Rust", "async"), renamed.tags)
        assertEquals("2099-01-01T00:00:00Z", renamed.updatedAt)
        assertEquals("其它字段原样保留", item.id, renamed.id)
    }

    @Test
    fun `rename onto an existing tag merges without duplicates`() {
        val item = sample().copy(tags = listOf("js", "JS", "rust"))
        val merged = item.withTagReplaced("js", "JS")!!

        assertEquals(listOf("JS", "rust"), merged.tags)
    }

    @Test
    fun `deleting a tag only removes that tag`() {
        val deleted = sample().withTagReplaced("rust", null)!!

        assertEquals(listOf("async"), deleted.tags)
    }

    @Test
    fun `no-op tag operations return null so callers skip the write`() {
        assertNull("没有这个标签", sample().withTagReplaced("kotlin", "Kotlin"))
        assertNull("同名替换不算变化", sample().withTagReplaced("rust", "rust"))
    }

    private companion object {
        const val SYNC_SCHEMA = 1
    }
}
