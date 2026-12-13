package io.xflow.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.xflow.ui.LocalMotionScale
import io.xflow.ui.LocalXFlowMotion
import io.xflow.ui.XFlowMotionScheme
import io.xflow.ui.XFlowMotionSpecs
import io.xflow.ui.rememberSystemMotionScale

/**
 * 深青绿主题（light / dark 都写全，不留 M3 默认的紫灰当漏网之鱼）。
 *
 * 用 [expressiveLightColorScheme] 当浅色底座：M3E 在标准角色外还多给了
 * `surfaceContainerHighest`、`surfaceDim/Bright` 之类的层级，直接 `darkColorScheme()`
 * 会剩下官方默认值，深色下的卡片、抽屉一混用就露出紫色底子。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val LightColorScheme = expressiveLightColorScheme().copy(
    primary = PrimaryLight,
    onPrimary = OnPrimaryLight,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = OnPrimaryContainerLight,
    inversePrimary = InversePrimaryLight,
    secondary = SecondaryLight,
    onSecondary = OnSecondaryLight,
    secondaryContainer = SecondaryContainerLight,
    onSecondaryContainer = OnSecondaryContainerLight,
    tertiary = TertiaryLight,
    onTertiary = OnTertiaryLight,
    tertiaryContainer = TertiaryContainerLight,
    onTertiaryContainer = OnTertiaryContainerLight,
    primaryFixed = PrimaryFixed,
    primaryFixedDim = PrimaryFixedDim,
    onPrimaryFixed = OnPrimaryFixed,
    onPrimaryFixedVariant = OnPrimaryFixedVariant,
    secondaryFixed = SecondaryFixed,
    secondaryFixedDim = SecondaryFixedDim,
    onSecondaryFixed = OnSecondaryFixed,
    onSecondaryFixedVariant = OnSecondaryFixedVariant,
    tertiaryFixed = TertiaryFixed,
    tertiaryFixedDim = TertiaryFixedDim,
    onTertiaryFixed = OnTertiaryFixed,
    onTertiaryFixedVariant = OnTertiaryFixedVariant,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceTint = SurfaceTintLight,
    inverseSurface = InverseSurfaceLight,
    inverseOnSurface = InverseOnSurfaceLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    scrim = ScrimLight,
    surfaceDim = SurfaceDimLight,
    surfaceBright = SurfaceBrightLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val DarkColorScheme = expressiveLightColorScheme().copy(
    primary = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,
    inversePrimary = InversePrimaryDark,
    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = SecondaryContainerDark,
    onSecondaryContainer = OnSecondaryContainerDark,
    tertiary = TertiaryDark,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = TertiaryContainerDark,
    onTertiaryContainer = OnTertiaryContainerDark,
    primaryFixed = PrimaryFixed,
    primaryFixedDim = PrimaryFixedDim,
    onPrimaryFixed = OnPrimaryFixed,
    onPrimaryFixedVariant = OnPrimaryFixedVariant,
    secondaryFixed = SecondaryFixed,
    secondaryFixedDim = SecondaryFixedDim,
    onSecondaryFixed = OnSecondaryFixed,
    onSecondaryFixedVariant = OnSecondaryFixedVariant,
    tertiaryFixed = TertiaryFixed,
    tertiaryFixedDim = TertiaryFixedDim,
    onTertiaryFixed = OnTertiaryFixed,
    onTertiaryFixedVariant = OnTertiaryFixedVariant,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    surfaceTint = SurfaceTintDark,
    inverseSurface = InverseSurfaceDark,
    inverseOnSurface = InverseOnSurfaceDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    scrim = ScrimDark,
    surfaceDim = SurfaceDimDark,
    surfaceBright = SurfaceBrightDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val TerracottaLightColorScheme = expressiveLightColorScheme().copy(
    primary = TerracottaPrimaryLight,
    onPrimary = TerracottaOnPrimaryLight,
    primaryContainer = TerracottaPrimaryContainerLight,
    onPrimaryContainer = TerracottaOnPrimaryContainerLight,
    inversePrimary = TerracottaInversePrimaryLight,
    secondary = TerracottaSecondaryLight,
    onSecondary = TerracottaOnSecondaryLight,
    secondaryContainer = TerracottaSecondaryContainerLight,
    onSecondaryContainer = TerracottaOnSecondaryContainerLight,
    tertiary = TerracottaTertiaryLight,
    onTertiary = TerracottaOnTertiaryLight,
    tertiaryContainer = TerracottaTertiaryContainerLight,
    onTertiaryContainer = TerracottaOnTertiaryContainerLight,
    primaryFixed = TerracottaPrimaryFixed,
    primaryFixedDim = TerracottaPrimaryFixedDim,
    onPrimaryFixed = TerracottaOnPrimaryFixed,
    onPrimaryFixedVariant = TerracottaOnPrimaryFixedVariant,
    secondaryFixed = TerracottaSecondaryFixed,
    secondaryFixedDim = TerracottaSecondaryFixedDim,
    onSecondaryFixed = TerracottaOnSecondaryFixed,
    onSecondaryFixedVariant = TerracottaOnSecondaryFixedVariant,
    tertiaryFixed = TerracottaTertiaryFixed,
    tertiaryFixedDim = TerracottaTertiaryFixedDim,
    onTertiaryFixed = TerracottaOnTertiaryFixed,
    onTertiaryFixedVariant = TerracottaOnTertiaryFixedVariant,
    error = TerracottaErrorLight,
    onError = TerracottaOnErrorLight,
    errorContainer = TerracottaErrorContainerLight,
    onErrorContainer = TerracottaOnErrorContainerLight,
    background = TerracottaBackgroundLight,
    onBackground = TerracottaOnBackgroundLight,
    surface = TerracottaSurfaceLight,
    onSurface = TerracottaOnSurfaceLight,
    surfaceVariant = TerracottaSurfaceVariantLight,
    onSurfaceVariant = TerracottaOnSurfaceVariantLight,
    surfaceTint = TerracottaSurfaceTintLight,
    inverseSurface = TerracottaInverseSurfaceLight,
    inverseOnSurface = TerracottaInverseOnSurfaceLight,
    outline = TerracottaOutlineLight,
    outlineVariant = TerracottaOutlineVariantLight,
    scrim = TerracottaScrimLight,
    surfaceDim = TerracottaSurfaceDimLight,
    surfaceBright = TerracottaSurfaceBrightLight,
    surfaceContainerLowest = TerracottaSurfaceContainerLowestLight,
    surfaceContainerLow = TerracottaSurfaceContainerLowLight,
    surfaceContainer = TerracottaSurfaceContainerLight,
    surfaceContainerHigh = TerracottaSurfaceContainerHighLight,
    surfaceContainerHighest = TerracottaSurfaceContainerHighestLight,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val TerracottaDarkColorScheme = expressiveLightColorScheme().copy(
    primary = TerracottaPrimaryDark,
    onPrimary = TerracottaOnPrimaryDark,
    primaryContainer = TerracottaPrimaryContainerDark,
    onPrimaryContainer = TerracottaOnPrimaryContainerDark,
    inversePrimary = TerracottaInversePrimaryDark,
    secondary = TerracottaSecondaryDark,
    onSecondary = TerracottaOnSecondaryDark,
    secondaryContainer = TerracottaSecondaryContainerDark,
    onSecondaryContainer = TerracottaOnSecondaryContainerDark,
    tertiary = TerracottaTertiaryDark,
    onTertiary = TerracottaOnTertiaryDark,
    tertiaryContainer = TerracottaTertiaryContainerDark,
    onTertiaryContainer = TerracottaOnTertiaryContainerDark,
    primaryFixed = TerracottaPrimaryFixed,
    primaryFixedDim = TerracottaPrimaryFixedDim,
    onPrimaryFixed = TerracottaOnPrimaryFixed,
    onPrimaryFixedVariant = TerracottaOnPrimaryFixedVariant,
    secondaryFixed = TerracottaSecondaryFixed,
    secondaryFixedDim = TerracottaSecondaryFixedDim,
    onSecondaryFixed = TerracottaOnSecondaryFixed,
    onSecondaryFixedVariant = TerracottaOnSecondaryFixedVariant,
    tertiaryFixed = TerracottaTertiaryFixed,
    tertiaryFixedDim = TerracottaTertiaryFixedDim,
    onTertiaryFixed = TerracottaOnTertiaryFixed,
    onTertiaryFixedVariant = TerracottaOnTertiaryFixedVariant,
    error = TerracottaErrorDark,
    onError = TerracottaOnErrorDark,
    errorContainer = TerracottaErrorContainerDark,
    onErrorContainer = TerracottaOnErrorContainerDark,
    background = TerracottaBackgroundDark,
    onBackground = TerracottaOnBackgroundDark,
    surface = TerracottaSurfaceDark,
    onSurface = TerracottaOnSurfaceDark,
    surfaceVariant = TerracottaSurfaceVariantDark,
    onSurfaceVariant = TerracottaOnSurfaceVariantDark,
    surfaceTint = TerracottaSurfaceTintDark,
    inverseSurface = TerracottaInverseSurfaceDark,
    inverseOnSurface = TerracottaInverseOnSurfaceDark,
    outline = TerracottaOutlineDark,
    outlineVariant = TerracottaOutlineVariantDark,
    scrim = TerracottaScrimDark,
    surfaceDim = TerracottaSurfaceDimDark,
    surfaceBright = TerracottaSurfaceBrightDark,
    surfaceContainerLowest = TerracottaSurfaceContainerLowestDark,
    surfaceContainerLow = TerracottaSurfaceContainerLowDark,
    surfaceContainer = TerracottaSurfaceContainerDark,
    surfaceContainerHigh = TerracottaSurfaceContainerHighDark,
    surfaceContainerHighest = TerracottaSurfaceContainerHighestDark,
)

private val XFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val TerracottaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

internal fun themeColorScheme(appTheme: AppTheme, darkTheme: Boolean): ColorScheme =
    when (appTheme) {
        AppTheme.SILICON_TEAL -> if (darkTheme) DarkColorScheme else LightColorScheme
        AppTheme.TERRACOTTA -> if (darkTheme) TerracottaDarkColorScheme else TerracottaLightColorScheme
    }

internal fun themeShapes(appTheme: AppTheme): Shapes =
    when (appTheme) {
        AppTheme.SILICON_TEAL -> XFlowShapes
        AppTheme.TERRACOTTA -> TerracottaShapes
    }

/**
 * @param dynamicColor 默认关掉：品牌主题是这个 App 的辨识度，跟着系统取色会被
 *   壁纸的紫/粉盖掉。想临时看动态色可以传 true。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun XFlowTheme(
    appTheme: AppTheme = AppTheme.SILICON_TEAL,
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        else -> themeColorScheme(appTheme, darkTheme)
    }
    val shapes = themeShapes(appTheme)

    // 动效档位与系统动画缩放一起下发：组件只认 XFlowMotion.specs，不再自己造 spec。
    val motionSpecs = remember { XFlowMotionSpecs(XFlowMotionScheme) }
    val motionScale = rememberSystemMotionScale()

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = XFlowMotionScheme,
        shapes = shapes,
        typography = Typography,
    ) {
        CompositionLocalProvider(
            LocalXFlowMotion provides motionSpecs,
            LocalMotionScale provides motionScale,
            // Text 默认取 LocalContentColor；它的默认值是纯黑，只有 Surface 才会改写。
            // 首页里大量标题/行标题直接摆在 Box/Row 上（不是 Surface），深色主题下就变成
            // 黑字压黑底。这里给全局兜底，Surface 内部仍然会用各自的 contentColor。
            LocalContentColor provides colorScheme.onSurface,
            content = content,
        )
    }
}
