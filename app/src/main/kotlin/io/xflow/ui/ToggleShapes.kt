package io.xflow.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * 独立 ToggleButton 的形状：平时是胶囊，按下 / 选中时变成方圆（M3E 的形状变形）。
 * 手动构造而不调 `ToggleButtonDefaults.shapes()`：这一版 material3 里它已不存在。
 *
 * remember 住：筛选条上每个 chip 每次重组都新建一组 Shapes，纯浪费。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun pillToggleShapes(): ToggleButtonShapes {
    val small = MaterialTheme.shapes.small
    val medium = MaterialTheme.shapes.medium
    return remember(small, medium) {
        ToggleButtonShapes(
            shape = RoundedCornerShape(50),
            pressedShape = small,
            checkedShape = medium,
        )
    }
}
