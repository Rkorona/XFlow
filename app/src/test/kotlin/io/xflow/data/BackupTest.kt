package io.xflow.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    private fun item(
        id: String,
        title: String? = "T",
        deleted: Boolean = false,
        rawExtra: String? = null,
    ): Item {
        val raw = JSONObject()
            .put("schema", 1)
            .put("id", id)
            .put("id_algo", 1)
            .put("url", "https://example.com/$id")
            .put("canonical_url", "https://example.com/$id")
            .put("title", title)
            .put("created_at", "2026-01-01T00:00:00Z")
            .put("updated_at", "2026-01-02T00:00:00Z")
            .put("deleted", deleted)
        if (rawExtra != null) raw.put("extra", JSONObject(rawExtra))
        return Item.fromJson(raw.toString())
    }

    @Test
    fun `roundtrip preserves unknown fields and tombstones`() {
        val live = item("aaaaaaaaaaaa", rawExtra = """{"highlight":"选中文字","scroll":0.42}""")
        val tombstone = item("bbbbbbbbbbbb", title = null, deleted = true)
        val folder = Folder.create("工作/前端")

        val text = Backup.serialize(listOf(live, tombstone), listOf(folder))
        val parsed = Backup.parse(text)

        assertEquals(2, parsed.items.size)
        assertEquals(1, parsed.folders.size)
        assertEquals(0, parsed.invalid)

        val restoredLive = parsed.items.first { it.id == live.id }
        assertTrue(restoredLive.toJson().contains("highlight"))
        assertTrue(restoredLive.toJson().contains("选中文字"))

        val restoredTombstone = parsed.items.first { it.id == tombstone.id }
        assertTrue(restoredTombstone.deleted)
        assertFalse(restoredTombstone.toJson().contains("\"title\""))
    }

    @Test
    fun `backup roundtrips field-level state`() {
        val state = ItemState()
            .withFavorite(true, "2026-01-02T00:00:00Z", "android-a")
            .withRead(true, "2026-01-02T00:01:00Z", "android-a")
            .withNote("读完第二章", "2026-01-02T00:02:00Z", "android-a")
            .withHighlight("选中的那句话", "注释", "2026-01-02T00:03:00Z", "ext-chrome")
        val item = item("aaaaaaaaaaaa").copy(state = state)

        val parsed = Backup.parse(Backup.serialize(listOf(item), emptyList())).items.single()

        assertTrue(parsed.state.isFavorite)
        assertTrue(parsed.state.isRead)
        assertEquals("读完第二章", parsed.state.noteText)
        assertEquals(1, parsed.state.highlights.size)
        assertEquals("选中的那句话", parsed.state.highlights.first().quote)
    }

    @Test
    fun `backup of a corrupt source stays small`() {
        val raw = JSONObject()
            .put("id", "aaaaaaaaaaaa")
            .put("url", "https://example.com/a")
            .put("source", "x".repeat(1_000_000))
            .toString()
        val item = Item.fromJson(raw)
        val backup = Backup.serialize(listOf(item), emptyList())
        assertTrue("备份不能把旧 source 再带出去", backup.length < 10_000)
        assertTrue(backup.contains("legacy"))
    }

    @Test
    fun `invalid items are counted not fatal`() {
        val text = """
            {
              "schema": 1,
              "items": [ {"id": "broken"} ],
              "folders": []
            }
        """.trimIndent()
        val parsed = Backup.parse(text)
        assertEquals(0, parsed.items.size)
        assertEquals(1, parsed.invalid)
    }

    @Test
    fun `missing arrays parse as empty`() {
        val parsed = Backup.parse("""{"schema":1}""")
        assertEquals(0, parsed.items.size)
        assertEquals(0, parsed.folders.size)
        assertEquals(0, parsed.invalid)
    }
}
