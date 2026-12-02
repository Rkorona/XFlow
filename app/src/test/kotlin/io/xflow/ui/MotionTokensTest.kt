package io.xflow.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 动效规范的三条底线，全部可以离线断言：
 *
 * 1. 时长 token 有明确次序（写错顺序 = 动画互相插队）。
 * 2. spec 必须可比较相等：主题重组后下游 `remember(spec)` 依赖 equals，
 *    一旦每次返回新实例（例如在组合里现造 `MotionScheme.expressive()`），
 *    正在跑的动画会整体重启。
 * 3. UI 源码里不许再出现裸 `tween(...)` / `animateItem()` 默认 spec，
 *    否则「统一动效」会在下一次改动里悄悄失效。
 */
class MotionTokensTest {

    @Test
    fun `duration tokens keep their order`() {
        val durations = listOf(
            XFlowMotion.QuickDuration,
            XFlowMotion.StandardDuration,
            XFlowMotion.NavigationDuration,
            XFlowMotion.EmphasizedDuration,
        )
        assertTrue("时长必须为正", durations.all { it > 0 })
        assertEquals("Quick < Standard", true, durations[0] < durations[1])
        assertEquals("Standard < Navigation", true, durations[1] < durations[2])
        assertEquals("Navigation < Emphasized", true, durations[2] < durations[3])
    }

    @Test
    fun `specs are equal across calls and instances`() {
        val a = XFlowMotionSpecs()
        val b = XFlowMotionSpecs()

        assertEquals(a.spatialFast<Float>(), a.spatialFast<Float>())
        assertEquals(a.spatialFast<Float>(), b.spatialFast<Float>())
        assertEquals(a.spatial<Float>(), b.spatial<Float>())
        assertEquals(a.fade<Float>(), b.fade<Float>())
        assertEquals(a.fadeFast<Color>(), b.fadeFast<Color>())
        assertEquals(a.itemPlacement(), b.itemPlacement())
    }

    @Test
    fun `item placement spec is reusable for offsets`() {
        val spec: FiniteAnimationSpec<IntOffset> = XFlowMotionSpecs().itemPlacement()
        assertEquals(XFlowMotionSpecs().itemPlacement(), spec)
    }

    @Test
    fun `ui sources do not hardcode motion specs`() {
        val uiRoot = File("src/main/kotlin/io/xflow/ui")
        assertTrue("找不到 UI 源码目录：${uiRoot.absolutePath}", uiRoot.isDirectory)

        // 用词边界而不是 contains：`ChronoUnit.DAYS.between(...)` 里也有 "tween("。
        val forbidden = listOf(
            Regex("(?<![A-Za-z])tween\\s*\\("),
            Regex("(?<![A-Za-z])spring\\s*\\("),
            Regex("animateItem\\(\\s*\\)"),
        )

        val offenders = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "MotionTokens.kt" }
            .flatMap { file ->
                file.readLines().withIndex()
                    .filter { (_, line) -> !line.isComment() }
                    .filter { (_, line) -> forbidden.any { it.containsMatchIn(line) } }
                    .map { (index, line) -> "${file.path}:${index + 1}: ${line.trim()}" }
            }
            .toList()

        assertTrue(
            "动效必须走 XFlowMotion.specs，不要自己写时长：\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }
}

private fun String.isComment(): Boolean {
    val trimmed = trimStart()
    return trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
}
