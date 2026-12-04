package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏夹树 = 注册表 ∪ 条目里出现的路径。
 *
 * 这层派生是扩展（只写条目、不写 `collections.json`）与 App 之间唯一的桥，
 * 所以守住三条：不重复注册表、祖先自动补齐、墓碑压制派生。
 */
class DerivedFoldersTest {

    private val now = "2026-01-01T00:00:00Z"

    private fun registered(path: String, deleted: Boolean = false) = Folder(
        id = Folder.idOf(path),
        path = path,
        createdAt = now,
        updatedAt = now,
        deleted = deleted,
    )

    private fun derive(registry: List<Folder>, referenced: List<String>) =
        deriveFolders(registry = registry, referencedPaths = referenced, now = now)

    @Test
    fun `条目引用的路径会补成收藏夹`() {
        val folders = derive(emptyList(), listOf("engineering"))
        assertEquals(1, folders.size)
        assertEquals("engineering", folders.single().path)
        assertEquals(Folder.idOf("engineering"), folders.single().id)
        assertFalse("派生节点不能是墓碑", folders.single().deleted)
        assertFalse("派生节点不能标 dirty，否则会被推成真记录", folders.single().dirty)
    }

    @Test
    fun `缺的祖先自动补齐`() {
        val folders = derive(emptyList(), listOf("工作/前端/React"))
        assertEquals(listOf("工作", "工作/前端", "工作/前端/React"), folders.map { it.path })
        // 层级关系仍然按 path 派生，树能正常展开
        assertEquals(Folder.idOf("工作/前端"), folders.last().parentId)
        assertEquals(Folder.idOf("工作"), folders[1].parentId)
        assertNull(folders.first().parentId)
    }

    @Test
    fun `注册表里已有的路径不重复也不被覆盖`() {
        val registry = listOf(
            Folder(
                id = Folder.idOf("工作"),
                path = "工作",
                createdAt = "2025-06-01T00:00:00Z",
                updatedAt = "2025-06-01T00:00:00Z",
                deleted = false,
            ),
        )
        val folders = derive(registry, listOf("工作/前端"))
        assertEquals(listOf("工作", "工作/前端"), folders.map { it.path })
        // 注册表那条原样保留（时间戳是别的设备写进来的，不能被"现在"冲掉）
        assertEquals("2025-06-01T00:00:00Z", folders.first().createdAt)
    }

    @Test
    fun `墓碑压掉整条链`() {
        val registry = listOf(registered("工作", deleted = true))
        // 「工作」被删过：另一台设备残留的条目不该让它和子级复活
        assertTrue(derive(registry, listOf("工作/前端")).isEmpty())
    }

    @Test
    fun `墓碑只压自己的子树`() {
        val registry = listOf(registered("旧/废", deleted = true))
        val folders = derive(registry, listOf("旧/废", "旧/留"))
        assertEquals(listOf("旧", "旧/留"), folders.map { it.path })
    }

    @Test
    fun `脏路径不造空收藏夹`() {
        // 手工/外部工具塞进来的非规范形态：派生出来也查不到成员，不如不显示
        assertTrue(derive(emptyList(), listOf("  ", "工作/", "/工作", "工作 ", "")).isEmpty())
    }

    @Test
    fun `同一条目重复引用只派生一次`() {
        val folders = derive(emptyList(), listOf("工作/前端", "工作/前端", "工作"))
        assertEquals(listOf("工作", "工作/前端"), folders.map { it.path })
    }
}
