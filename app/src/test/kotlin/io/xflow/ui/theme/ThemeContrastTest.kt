package io.xflow.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 配色回归测试：手调的主题最容易出的问题是「某个色对看着还行、实际读不清」。
 *
 * 按 WCAG 2.1 算对比度：正文 / 次级文字 ≥ 4.5:1，大字与图标 ≥ 3:1。
 * 只想拦住明显翻车的组合，不追求 AAA。
 */
class ThemeContrastTest {

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun contrast(foreground: Color, background: Color): Double {
        val a = luminance(foreground)
        val b = luminance(background)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun assertPair(name: String, fg: Color, bg: Color, min: Double = 4.5) {
        val ratio = contrast(fg, bg)
        assertTrue("$name 对比度 ${"%.2f".format(ratio)}:1 < $min:1", ratio >= min)
    }

    @Test
    fun lightSchemeStaysReadable() {
        // 正文与次级文字
        assertPair("body", OnSurfaceLight, SurfaceLight)
        assertPair("body / 卡片", OnSurfaceLight, SurfaceContainerHighLight)
        assertPair("secondary", OnSurfaceVariantLight, SurfaceLight)
        // 主色：链接、强调文字、选中项
        assertPair("primary / surface", PrimaryLight, SurfaceLight)
        assertPair("primary / 卡片", PrimaryLight, SurfaceContainerHighLight)
        assertPair("onPrimary / 绿底", OnPrimaryLight, PrimaryLight)
        // 深绿大卡片（设置页同步状态卡、导航栏选中胶囊）
        assertPair("onPrimaryContainer / primaryContainer", OnPrimaryContainerLight, PrimaryContainerLight)
        // 二级容器上的文字（筛选条选中态、封面渐变上的文字）
        assertPair("onSecondaryContainer / secondaryContainer", OnSecondaryContainerLight, SecondaryContainerLight)
        assertPair("onTertiaryContainer / tertiaryContainer", OnTertiaryContainerLight, TertiaryContainerLight)
        // 描边、错误色
        assertPair("outline / surface", OutlineLight, SurfaceLight, min = 3.0)
        assertPair("error / surface", ErrorLight, SurfaceLight)
        assertPair("onErrorContainer / errorContainer", OnErrorContainerLight, ErrorContainerLight)
    }

    @Test
    fun darkSchemeStaysReadable() {
        assertPair("body", OnSurfaceDark, SurfaceDark)
        assertPair("body / 卡片", OnSurfaceDark, SurfaceContainerHighDark)
        assertPair("secondary", OnSurfaceVariantDark, SurfaceDark)
        assertPair("primary / surface", PrimaryDark, SurfaceDark)
        assertPair("primary / 卡片", PrimaryDark, SurfaceContainerHighDark)
        assertPair("onPrimary / 亮绿底", OnPrimaryDark, PrimaryDark)
        assertPair("onPrimaryContainer / primaryContainer", OnPrimaryContainerDark, PrimaryContainerDark)
        assertPair("onSecondaryContainer / secondaryContainer", OnSecondaryContainerDark, SecondaryContainerDark)
        assertPair("onTertiaryContainer / tertiaryContainer", OnTertiaryContainerDark, TertiaryContainerDark)
        assertPair("outline / surface", OutlineDark, SurfaceDark, min = 3.0)
        assertPair("error / surface", ErrorDark, SurfaceDark)
        assertPair("onErrorContainer / errorContainer", OnErrorContainerDark, ErrorContainerDark)
    }

    /** 品牌色本身要真有「深绿」的份量，别在调整中被悄悄提亮成薄荷绿。 */
    @Test
    fun brandGreenKeepsItsWeight() {
        assertTrue("主色应比主容器更深", luminance(PrimaryLight) < luminance(PrimaryContainerLight))
        assertTrue("主色亮度应低于 0.06", luminance(PrimaryLight) < 0.06)
        assertTrue("浅色底应接近白", luminance(SurfaceLight) > 0.85)
        assertTrue("暗色底应接近黑", luminance(SurfaceDark) < 0.02)
    }

    @Test
    fun terracottaLightSchemeStaysReadable() {
        // 正文与次级文字
        assertPair("body", TerracottaOnSurfaceLight, TerracottaSurfaceLight)
        assertPair("body / 卡片", TerracottaOnSurfaceLight, TerracottaSurfaceContainerHighLight)
        assertPair("secondary", TerracottaOnSurfaceVariantLight, TerracottaSurfaceLight)
        // 主色：链接、强调文字、选中项
        assertPair("primary / surface", TerracottaPrimaryLight, TerracottaSurfaceLight)
        assertPair("primary / 卡片", TerracottaPrimaryLight, TerracottaSurfaceContainerHighLight)
        assertPair("onPrimary / primary", TerracottaOnPrimaryLight, TerracottaPrimaryLight)
        // 容器上的文字
        assertPair("onPrimaryContainer / primaryContainer", TerracottaOnPrimaryContainerLight, TerracottaPrimaryContainerLight)
        assertPair("onSecondaryContainer / secondaryContainer", TerracottaOnSecondaryContainerLight, TerracottaSecondaryContainerLight)
        assertPair("onTertiaryContainer / tertiaryContainer", TerracottaOnTertiaryContainerLight, TerracottaTertiaryContainerLight)
        // 描边、错误色
        assertPair("outline / surface", TerracottaOutlineLight, TerracottaSurfaceLight, min = 3.0)
        assertPair("error / surface", TerracottaErrorLight, TerracottaSurfaceLight)
        assertPair("onErrorContainer / errorContainer", TerracottaOnErrorContainerLight, TerracottaErrorContainerLight)
    }

    @Test
    fun terracottaDarkSchemeStaysReadable() {
        assertPair("body", TerracottaOnSurfaceDark, TerracottaSurfaceDark)
        assertPair("body / 卡片", TerracottaOnSurfaceDark, TerracottaSurfaceContainerHighDark)
        assertPair("secondary", TerracottaOnSurfaceVariantDark, TerracottaSurfaceDark)
        assertPair("primary / surface", TerracottaPrimaryDark, TerracottaSurfaceDark)
        assertPair("primary / 卡片", TerracottaPrimaryDark, TerracottaSurfaceContainerHighDark)
        assertPair("onPrimary / primary", TerracottaOnPrimaryDark, TerracottaPrimaryDark)
        assertPair("onPrimaryContainer / primaryContainer", TerracottaOnPrimaryContainerDark, TerracottaPrimaryContainerDark)
        assertPair("onSecondaryContainer / secondaryContainer", TerracottaOnSecondaryContainerDark, TerracottaSecondaryContainerDark)
        assertPair("onTertiaryContainer / tertiaryContainer", TerracottaOnTertiaryContainerDark, TerracottaTertiaryContainerDark)
        assertPair("outline / surface", TerracottaOutlineDark, TerracottaSurfaceDark, min = 3.0)
        assertPair("error / surface", TerracottaErrorDark, TerracottaSurfaceDark)
        assertPair("onErrorContainer / errorContainer", TerracottaOnErrorContainerDark, TerracottaErrorContainerDark)
    }

    @Test
    fun terracottaKeepsItsWeight() {
        assertTrue(
            "赤陶主色应比主容器更深",
            luminance(TerracottaPrimaryLight) < luminance(TerracottaPrimaryContainerLight),
        )
        assertTrue("赤陶浅色纸底应接近暖白", luminance(TerracottaSurfaceLight) > 0.85)
        assertTrue("赤陶暗色底应接近炭黑", luminance(TerracottaSurfaceDark) < 0.02)
    }

    @Test
    fun appThemeFromIdFallsBackToSiliconTeal() {
        assertEquals(AppTheme.SILICON_TEAL, AppTheme.fromId(null))
        assertEquals(AppTheme.SILICON_TEAL, AppTheme.fromId("unknown"))
        assertEquals(AppTheme.TERRACOTTA, AppTheme.fromId("terracotta"))
    }
}
