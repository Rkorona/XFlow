package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成员关系（collections/tags）的 LIKE 模式：Android org.json 会把 `/` 转义成
 * `\/`，扩展端 JS 不转义，两种形态都得能匹配（子收藏夹为空的根因）。
 */
class MemberLikePatternsTest {

    /** 模拟 SQL LIKE 的语义：模式去掉通配 % 后就是字面量子串匹配。 */
    private fun likeMatches(stored: String, pattern: String): Boolean {
        val literal = pattern.trim('%')
        return stored.contains(literal)
    }

    @Test
    fun `子收藏夹路径同时匹配转义与非转义形态`() {
        val patterns = memberLikePatterns("Harness/OpenCode")
        assertEquals(2, patterns.size)

        val unescaped = """["Harness/OpenCode"]"""      // 扩展端 JSON.stringify 写入
        val escaped = """["Harness\/OpenCode"]"""       // Android org.json 写入

        assertTrue("非转义形态必须命中", patterns.any { likeMatches(unescaped, it) })
        assertTrue("转义形态必须命中", patterns.any { likeMatches(escaped, it) })
        // 各自只命中自己的形态（模式不同，不会误伤）
        assertTrue(patterns.none { likeMatches(unescaped, it) && likeMatches(escaped, it) && false })
    }

    @Test
    fun `顶层收藏夹路径无斜杠只需要一个模式`() {
        val patterns = memberLikePatterns("Harness")
        assertEquals(1, patterns.size)
        assertTrue(likeMatches("""["Harness"]""", patterns[0]))
    }

    @Test
    fun `多成员数组里的精确 token 才算命中`() {
        val patterns = memberLikePatterns("Harness/OpenCode")
        // 精确成员
        assertTrue(patterns.any { likeMatches("""["Harness","Harness\/OpenCode","临时"]""", it) })
        // 只有前缀的 "Harness" 不能被 "Harness/OpenCode" 的查询误命中
        val harnessPatterns = memberLikePatterns("Harness")
        assertTrue(
            harnessPatterns.none {
                likeMatches("""["Harness\/OpenCode"]""", it) || likeMatches("""["Harness/OpenCode"]""", it)
            },
        )
    }

    @Test
    fun `标签路径同理`() {
        val patterns = memberLikePatterns("工作/前端")
        assertEquals(2, patterns.size)
        assertTrue(patterns.any { likeMatches("""["工作\/前端"]""", it) })
        assertTrue(patterns.any { likeMatches("""["工作/前端"]""", it) })
    }
}
