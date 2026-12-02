package io.xflow.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTest {

    @Test
    fun `normalize trims segments and drops empties`() {
        assertEquals("工作/前端", Folder.normalize(" 工作 / 前端 "))
        assertEquals("工作", Folder.normalize("工作/"))
        assertEquals("工作/前端", Folder.normalize("/工作//前端/"))
        assertNull(Folder.normalize(" / / "))
        assertNull(Folder.normalize(""))
    }

    @Test
    fun `same path always yields the same id`() {
        // 两台设备各自离线创建同名收藏夹 → 同 id → 同步天然合并
        assertEquals(Folder.idOf("工作/前端"), Folder.create("工作/前端").id)
        assertEquals(12, Folder.idOf("工作").length)
    }

    @Test
    fun `parentId is derived from the path`() {
        val child = Folder.create("工作/前端")
        assertEquals(Folder.idOf("工作"), child.parentId)
        assertEquals("前端", child.name)
        assertNull(Folder.create("工作").parentId)
        assertEquals("工作", Folder.create("工作").name)
    }

    @Test
    fun `deleted folder is serialised as a minimal tombstone`() {
        val deleted = Folder.create("工作").copy(deleted = true)
        val json = JSONObject(deleted.toJson())

        assertTrue(json.getBoolean("deleted"))
        assertEquals(deleted.id, json.getString("id"))

        // 墓碑不该留下收藏夹结构
        assertFalse(json.has("path"))
    }

    @Test
    fun `folder file round-trips through json`() {
        val file = FolderFile.of(
            listOf(
                Folder.create("工作"),
                Folder.create("工作/前端", createdAt = "2026-01-01T00:00:00Z"),
            ),
        )
        val parsed = FolderFile.fromJson(file.toJson())!!

        assertEquals(FolderFile.SCHEMA, parsed.schema)
        assertEquals(2, parsed.folders.size)
        val child = parsed.folders.first { it.path == "工作/前端" }
        assertEquals(Folder.idOf("工作/前端"), child.id)
        assertEquals(Folder.idOf("工作"), child.parentId)
    }

    @Test
    fun `folder file keeps tombstones so deletion wins over stale copies`() {
        val file = FolderFile.of(listOf(Folder.create("工作").copy(deleted = true)))
        val arr = JSONObject(file.toJson()).getJSONArray("folders")

        assertEquals(1, arr.length())
        assertTrue(arr.getJSONObject(0).getBoolean("deleted"))
        assertTrue(FolderFile.fromJson(file.toJson())!!.folders.first().deleted)
    }

    @Test
    fun `malformed folder file returns null instead of throwing`() {
        assertNull(FolderFile.fromJson("not json"))
        // 空对象不算坏文件：只是没有任何收藏夹
        assertEquals(0, FolderFile.fromJson("{}")!!.folders.size)
    }
}
