package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成员关系（collections/tags）的 LIKE 模式：Android org.json 会把 `/` 转义成
 * `\/`，扩展端 JS 不转义，两种形态都得能匹配（子收藏夹为空的根因）。
 *
 * 这里按 SQLite 的 `LIKE ... ESCAPE '\'` 语义实现一个最小匹配器，避免测试
 * 自己发明一套和真实查询不一致的规则。
 */
class MemberLikePatternsTest {

    private fun likeMatches(stored: String, pattern: String): Boolean {
        val regex = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' && i + 1 < pattern.length -> {
                    regex.append(Regex.escape(pattern[i + 1].toString()))
                    i += 2
                }
                c == '%' -> {
                    regex.append(".*")
                    i++
                }
                c == '_' -> {
                    regex.append('.')
                    i++
                }
                else -> {
                    regex.append(Regex.escape(c.toString()))
                    i++
                }
            }
        }
        regex.append('$')
        return Regex(regex.toString()).matches(stored)
    }

    private fun patternsMatch(stored: String, patterns: List<String>): Boolean =
        patterns.any { likeMatches(stored, it) }

    @Test
    fun `子收藏夹路径同时匹配转义与非转义形态`() {
        val patterns = memberLikePatterns("Harness/OpenCode")
        assertEquals(2, patterns.size)

        val unescaped = """["Harness/OpenCode"]"""      // 扩展端 JSON.stringify 写入
        val escaped = """["Harness\/OpenCode"]"""       // Android org.json 写入

        assertTrue("非转义形态必须命中", patternsMatch(unescaped, patterns))
        assertTrue("转义形态必须命中", patternsMatch(escaped, patterns))
    }

    @Test
    fun `顶层收藏夹路径无斜杠只需要一个模式`() {
        val patterns = memberLikePatterns("Harness")
        assertEquals(1, patterns.size)
        assertTrue(patternsMatch("""["Harness"]""", patterns))
    }

    @Test
    fun `多成员数组里的精确 token 才算命中`() {
        val patterns = memberLikePatterns("Harness/OpenCode")
        assertTrue(patternsMatch("""["Harness","Harness\/OpenCode","临时"]""", patterns))

        // 只有前缀的 "Harness" 不能被 "Harness/OpenCode" 的查询误命中
        val harnessPatterns = memberLikePatterns("Harness")
        assertFalse(patternsMatch("""["Harness\/OpenCode"]""", harnessPatterns))
        assertFalse(patternsMatch("""["Harness/OpenCode"]""", harnessPatterns))
    }

    @Test
    fun `标签路径同理`() {
        val patterns = memberLikePatterns("工作/前端")
        assertEquals(2, patterns.size)
        assertTrue(patternsMatch("""["工作\/前端"]""", patterns))
        assertTrue(patternsMatch("""["工作/前端"]""", patterns))
    }

    @Test
    fun `标签里的百分号按字面量匹配`() {
        val patterns = memberLikePatterns("100%")
        assertTrue(patternsMatch("""["100%"]""", patterns))
        assertFalse("未转义的 % 会误命中 1000", patternsMatch("""["1000"]""", patterns))
    }

    @Test
    fun `搜索词里的 LIKE 通配符被转义`() {
        val contains = likeContains("100%_done")
        assertEquals("%100\\%\\_done%", contains)
        assertTrue(likeMatches("前缀 100%_done 后缀", contains))
        assertFalse(likeMatches("1000Xdone", contains))
    }

    @Test
    fun `搜索覆盖 tags 和 collections`() {
        val (where, args) = itemFilterFor("前端", collection = null, tag = null)
        assertTrue(where.contains("tags LIKE ?"))
        assertTrue(where.contains("collections LIKE ?"))
        assertEquals("五个参数对应五个 LIKE", 5, args.size)
        assertTrue(args.all { it == "%前端%" })
    }

    @Test
    fun `site 同时匹配裸域名和子域名`() {
        val (where, args) = itemFilterFor(null, null, null, site = "https://Github.com/explore")
        assertTrue(where.contains("url LIKE ? ESCAPE"))
        assertEquals(8, args.size)
        assertTrue(args.any { it == "%://github.com/%" })
        assertTrue(args.any { it == "%://%.github.com/%" })
        assertFalse("不能用无边界 % 前缀，否则命中 github.com.evil.com", args.any { it == "%://github.com%" })
    }

    @Test
    fun `未打标签只看空数组`() {
        val (where, args) = itemFilterFor(null, null, null, untagged = true)
        assertTrue(where.contains("tags IS NULL OR tags = '[]'"))
        assertEquals(0, args.size)
    }

    @Test
    fun `未分类只看空 collections`() {
        val (where, args) = itemFilterFor(null, null, null, unfiled = true)
        assertTrue(where, where.contains(NO_COLLECTION))
        assertEquals("未分类不需要绑定参数", 0, args.size)
        // 与 untagged 是两个不同列，不能共用判定
        assertFalse(where.contains("tags"))
    }

    @Test
    fun `收藏夹筛选同时生成两种 JSON 转义形态`() {        val (where, args) = itemFilterFor(null, collection = "工作/前端", tag = null)
        assertTrue(where.contains("collections LIKE ? ESCAPE"))
        assertEquals(2, args.size)
        assertTrue(args.any { it == "%\"工作/前端\"%" })
        assertTrue(args.any { it == "%\"工作\\\\/前端\"%" })
    }
}
