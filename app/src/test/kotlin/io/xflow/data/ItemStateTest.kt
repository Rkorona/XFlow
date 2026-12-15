package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemStateTest {

    @Test
    fun `merge picks the later value for each field independently`() {
        val local = ItemState(
            favorite = StateEntry("1", "2026-01-02T00:00:00Z", "a"),
            note = StateEntry("旧笔记", "2026-01-01T00:00:00Z", "a"),
        )
        val remote = ItemState(
            favorite = StateEntry("0", "2026-01-01T00:00:00Z", "b"),
            note = StateEntry("新笔记", "2026-01-03T00:00:00Z", "b"),
        )

        val merged = local.merge(remote)
        assertTrue("favorite 取本地较新的 1", merged.isFavorite)
        assertEquals("新笔记", merged.noteText)
    }

    @Test
    fun `same timestamp uses device as deterministic tie-breaker`() {
        val a = ItemState(favorite = StateEntry("1", "2026-01-02T00:00:00Z", "android-a"))
        val b = ItemState(favorite = StateEntry("0", "2026-01-02T00:00:00Z", "android-z"))

        assertEquals("device 字典序大者胜", b.favorite, a.merge(b).favorite)
        assertEquals("反向合并结果一致", b.favorite, b.merge(a).favorite)
    }

    @Test
    fun `highlights union by quote and keep the newer note`() {
        val a = ItemState(
            highlights = listOf(
                ItemHighlight("同一句", "旧", "2026-01-01T00:00:00Z", "a"),
                ItemHighlight("只在一端", null, "2026-01-01T00:00:00Z", "a"),
            ),
        )
        val b = ItemState(
            highlights = listOf(
                ItemHighlight("同一句", "新", "2026-01-02T00:00:00Z", "b"),
            ),
        )

        val merged = a.merge(b).highlights
        assertEquals(2, merged.size)
        assertEquals("新", merged.first { it.quote == "同一句" }.note)
        assertEquals("合并方向不能改变赢家", a.merge(b).highlights, b.merge(a).highlights)
    }

    @Test
    fun `clearing a note wins over an older value`() {
        val local = ItemState(note = StateEntry(null, "2026-01-02T00:00:00Z", "a"))
        val remote = ItemState(note = StateEntry("旧笔记", "2026-01-01T00:00:00Z", "b"))
        assertEquals(null, local.merge(remote).noteText)
    }

    @Test
    fun `unknown state subkeys survive parse merge and serialise`() {
        val local = ItemState.fromJson(
            org.json.JSONObject(
                """{"favorite":{"value":"1","at":"2026-01-01T00:00:00Z","device":"a"},"future":{"x":1}}""",
            ),
        )
        val remote = ItemState.fromJson(
            org.json.JSONObject("""{"future":{"x":2},"another":"keep"}"""),
        )
        val merged = local.merge(remote)
        val json = merged.toJson()

        assertEquals("同键冲突按字典序取大者（确定性）", 2, json.getJSONObject("future").getInt("x"))
        assertEquals("keep", json.getString("another"))
        assertEquals("1", json.getJSONObject("favorite").getString("value"))
        assertEquals(
            "合并方向不影响结果",
            merged.unknownJson,
            remote.merge(local).unknownJson,
        )
        // 键顺序不同但语义相同的 state 必须判等，否则两台设备会反复标脏空推。
        val reordered = ItemState.fromJson(
            org.json.JSONObject(
                """{"future":{"x":2},"favorite":{"value":"1","at":"2026-01-01T00:00:00Z","device":"a"},"another":"keep"}""",
            ),
        )
        assertEquals(reordered.unknownJson, merged.unknownJson)
        assertEquals(reordered, merged)
        assertFalse("带未知子键的 state 不能被视为空", merged.isEmpty)
    }

    @Test
    fun `empty state serialises to an empty object`() {
        assertEquals(0, ItemState().toJson().length())
        assertTrue(ItemState.fromJson(null).isEmpty)
        assertFalse(ItemState(favorite = StateEntry("0", "t", "d")).isEmpty)
    }
}
