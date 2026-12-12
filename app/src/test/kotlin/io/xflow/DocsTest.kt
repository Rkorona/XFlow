package io.xflow

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文档守门：只检查两类「一定会腐烂」的引用，不检查措辞。
 *
 * 1. 代码注释里的 `ADR 0002 / D7` 必须能在 ADR 里找到 `### D7` 章节；
 * 2. README / ADR / spec 里提到的仓库内路径必须真实存在。
 *
 * ROADMAP 故意不参与路径检查：它记的是**将来**要写的文件。
 */
class DocsTest {

    private val root: File = listOf(File(".."), File("."))
        .firstOrNull { File(it, "README.md").isFile }
        ?: error("找不到仓库根目录（单测工作目录应为 app/）")

    private val adr = File(root, "docs/adr/0002-sync-via-github-repo.md")

    @Test
    fun `代码里的 ADR 章节引用都能落到文档`() {
        // D 章节分居多个 ADR（0002 是同步，0010 是字段级状态）：「ADR 0002 / D7」这种
        // 带编号的必须落在**那个** ADR 里，「ADR D7」不带编号的只要能在任一 ADR 找到即可。
        // 旧写法只读 0002，引用 ADR 0010 的 D10.x 会被误报成不存在。
        val adrFiles = File(root, "docs/adr").listFiles { f -> f.extension == "md" }.orEmpty()
        assertTrue("docs/adr 下没有任何 ADR", adrFiles.isNotEmpty())
        val headingsByAdr = adrFiles.associate { file ->
            file.name.takeWhile { it.isDigit() } to Regex("(?m)^### D(\\d+)")
                .findAll(file.readText())
                .map { it.groupValues[1] }
                .toSet()
        }
        val allHeadings = headingsByAdr.values.flatten().toSet()
        assertTrue("ADR 里没有任何 D 章节，正则或文档结构变了", allHeadings.isNotEmpty())

        val sources = listOf(
            File(root, "app/src/main/kotlin"),
            File(root, "extension/src"),
        ).flatMap { dir -> dir.walkTopDown().filter { it.extension in setOf("kt", "js", "mjs") } }

        val missing = sources.flatMap { file ->
            val path = file.relativeTo(root).path
            val text = file.readText()
            val qualified = Regex("ADR (\\d{4})[^\\n]{0,24}?D(\\d+)").findAll(text).mapNotNull { m ->
                val (number, d) = m.destructured
                if (headingsByAdr[number]?.contains(d) == true) null else "D$d ← $path（ADR $number）"
            }
            val bare = Regex("ADR(?! \\d{4})[^\\n]{0,24}?D(\\d+)").findAll(text).mapNotNull { m ->
                val d = m.groupValues[1]
                if (d in allHeadings) null else "D$d ← $path"
            }
            qualified + bare
        }.toList()

        assertTrue(
            "这些注释引用了 ADR 里不存在的章节：\n" + missing.joinToString("\n"),
            missing.isEmpty(),
        )
    }

    @Test
    fun `文档里提到的仓库路径都存在`() {
        val docs = listOfNotNull(
            File(root, "README.md").takeIf { it.isFile },
            File(root, "docs/spec/motion.md").takeIf { it.isFile },
            File(root, "docs/spec/collections-v1.md").takeIf { it.isFile },
            adr.takeIf { it.isFile },
        )
        val prefixes = listOf("app/", "docs/", "extension/", "tools/")
        val suffixes = listOf("md", "kt", "js", "mjs", "py", "tsv", "json", "gradle", "kts", "toml")

        val missing = docs.flatMap { doc ->
            Regex("`([^`\\n]+)`").findAll(doc.readText())
                .map { it.groupValues[1].trim() }
                .filter { path ->
                    prefixes.any { path.startsWith(it) } &&
                        path.substringAfterLast('.', "") in suffixes &&
                        listOf("{", "*", "<", " ", "://").none { it in path } &&
                        !path.startsWith("app/build/")
                }
                .filterNot { File(root, it).exists() }
                .map { "${doc.relativeTo(root).path} → $it" }
        }.toList()

        assertTrue(
            "文档提到了不存在的路径（改名/删除后没同步）：\n" + missing.joinToString("\n"),
            missing.isEmpty(),
        )
    }

    @Test
    fun `ADR 依赖的测试向量还在`() {
        // 删掉它会让 CanonicalizerTest / 扩展测试同时红，所以单独守一道
        assertTrue(
            "缺少 docs/spec/canonicalize-v1.tsv（跑 python3 tools/gen_spec.py）",
            File(root, "docs/spec/canonicalize-v1.tsv").isFile,
        )
    }
}
