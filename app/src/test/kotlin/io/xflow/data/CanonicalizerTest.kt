package io.xflow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 逐条跑 `docs/spec/canonicalize-v1.tsv`。
 *
 * 这个测试是"三端一致"的守门员：如果 Kotlin 实现和规范漂移，
 * 同一个 URL 就会在不同设备上生成不同 ID，表现为重复条目。
 */
class CanonicalizerTest {

    private data class Case(val input: String, val canonical: String, val id: String)

    private fun cases(): List<Case> {
        // 单测工作目录是 app/
        val f = sequenceOf(
            File("../docs/spec/canonicalize-v1.tsv"),
            File("docs/spec/canonicalize-v1.tsv"),
        ).firstOrNull { it.exists() }
            ?: error("找不到 docs/spec/canonicalize-v1.tsv（先跑 tools/gen_spec.py）")

        return f.readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (input, canonical, id) = line.split('\t')
                Case(input, canonical, id)
            }
    }

    @Test
    fun `spec file is present and non-trivial`() {
        assertTrue("规范向量太少，检查 tools/gen_spec.py", cases().size >= 20)
    }

    @Test
    fun `canonicalize matches the spec`() {
        val failures = cases().mapNotNull { c ->
            val actual = runCatching { Canonicalizer.canonicalize(c.input) }
                .getOrElse { "EXCEPTION: ${it.message}" }
            if (actual == c.canonical) null else "${c.input}\n  期望: ${c.canonical}\n  实际: $actual"
        }
        assertTrue("canonicalize 与规范不符:\n" + failures.joinToString("\n\n"), failures.isEmpty())
    }

    @Test
    fun `item id matches the spec`() {
        val failures = cases().mapNotNull { c ->
            val actual = Canonicalizer.idOf(c.input)
            if (actual == c.id) null else "${c.input} 期望 ${c.id} 实际 $actual"
        }
        assertTrue("item id 与规范不符:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `input normalization repairs common manual-entry mistakes`() {
        assertEquals("https://github.com", Canonicalizer.normalizeInput("https:/github.com"))
        assertEquals("https://github.com", Canonicalizer.normalizeInput("https:github.com"))
        assertEquals("https://github.com", Canonicalizer.normalizeInput("//github.com"))
        assertEquals("https://github.com", Canonicalizer.normalizeInput("github.com"))
        assertEquals("http://example.com", Canonicalizer.normalizeInput("http:/example.com"))

        // 结尾有没有 / 都可以；缺的是 scheme 后面的双斜杠。
        val withSlash = Canonicalizer.canonicalize("https://github.com/")
        val withoutSlash = Canonicalizer.canonicalize("https://github.com")
        assertEquals(withSlash, withoutSlash)
        assertEquals(withSlash, Canonicalizer.canonicalize(Canonicalizer.normalizeInput("https:/github.com")))
    }

    @Test
    fun `invalid input still fails with an actionable message`() {
        val error = runCatching { Canonicalizer.canonicalize("https:/") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message.orEmpty().contains("以 http:// 或 https:// 开头"))
    }

    @Test
    fun `id is stable across canonical inputs of the same page`() {
        val variants = listOf(
            "https://example.com/post",
            "https://example.com/post/",
            "https://EXAMPLE.com/post",
            "https://example.com/post#comments",
            "https://example.com/post?utm_source=twitter",
            "https://example.com:443/post?utm_medium=x&fbclid=y",
        )
        val ids = variants.map(Canonicalizer::idOf).distinct()
        assertEquals("同一页面的多种写法应当折叠成同一个 id: $ids", 1, ids.size)
    }

    @Test
    fun `scheme and path case are preserved`() {
        assertTrue(Canonicalizer.idOf("http://example.com/a") != Canonicalizer.idOf("https://example.com/a"))
        assertTrue(Canonicalizer.idOf("https://example.com/Path") != Canonicalizer.idOf("https://example.com/path"))
    }

    @Test
    fun `repo path shards by id prefix`() {
        assertEquals("items/3f/3fa8c1d2e4b5.json", Canonicalizer.repoPathFor("3fa8c1d2e4b5"))
    }
}
