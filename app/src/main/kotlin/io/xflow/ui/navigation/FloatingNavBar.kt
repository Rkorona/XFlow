package io.xflow.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.xflow.ui.XFlowMotion

object FloatingNavBarDefaults {
    /** 底部悬浮导航栏占的高度：页面内容 / snackbar 要给它让位。 */
    val ContentBottomInset: Dp = 84.dp
}

/**
 * Material 3 Expressive 悬浮导航栏。
 *
 * 选中的页签展开成「图标 + 文字」胶囊，其余页签只留图标；
 * [scrollBehavior] 要和根布局的 `nestedScroll` 共用，这样列表下滑时整条栏滑走、
 * 上滑时再回来。
 *
 * 这里刻意不收尾部按钮（M3 的 `floatingActionButton` 槽位会把按钮排进同一行，
 * 切页时栏宽跟着按钮一起变，过渡很僵硬）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingNavBar(
    current: Destination?,
    onSelect: (Destination) -> Unit,
    scrollBehavior: FloatingToolbarScrollBehavior,
    modifier: Modifier = Modifier,
) {
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier.height(52.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        scrollBehavior = scrollBehavior,
    ) {
        Destination.entries.forEach { destination ->
            FloatingNavItem(
                destination = destination,
                selected = destination == current,
                onClick = { onSelect(destination) },
                modifier = Modifier.padding(horizontal = 1.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingNavItem(
    destination: Destination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = XFlowMotion.specs
    val colors = MaterialTheme.colorScheme
    val label = destination.label
    // 宽度 / 底色 / 文字淡入淡出必须同一档速度收尾，否则就会“僵”。
    //
    // M3E expressive 的两组弹簧差得很多：
    //   spatial (0.8 / 380)     尾巴拖到 500ms 以上，还带轻微回弹
    //   effects (1.0 / 1600)    约 200ms 就完了
    // 之前宽度用空间档、颜色/淡入淡出用效果档，于是：文字 200ms 就淡完了，
    // 空胶囊还要再硬缩 300ms —— 那截“空转”就是看上去不自然的来源。
    // 这里统一用快档：spatialFast（≈250ms，带一点回弹）+ fastEffects（≈130ms）。
    val sizeSpec = motion.spatialFast<IntSize>()
    val fadeSpec = motion.fadeFast<Float>()
    val colorSpec = motion.fadeFast<Color>()
    val interactionSource = remember(destination) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = motion.fadeFast(),
        label = "navItemPressScale",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.045f else 1f,
        animationSpec = motion.spatialFast(),
        label = "navItemIconScale",
    )

    val containerColor by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer else Color.Transparent,
        animationSpec = colorSpec,
        label = "navItemContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "navItemContent",
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .background(containerColor)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
                interactionSource = interactionSource,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (selected) destination.selectedIcon else destination.icon,
            // 选中时文字可见并承担无障碍名称，未选中时图标自己当名称
            contentDescription = if (selected) null else label,
            tint = contentColor,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
        )
        AnimatedVisibility(
            visible = selected,
            // clip 保留：胶囊形状不裁的话，收起的头几帧会看到文字溢出到背景外。
            // 展开方向固定为 Start，图标定住、宽度的边往右长，方向不打架。
            enter = expandHorizontally(sizeSpec, expandFrom = Alignment.Start) + fadeIn(fadeSpec),
            exit = shrinkHorizontally(sizeSpec, shrinkTowards = Alignment.Start) + fadeOut(fadeSpec),
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(start = 6.dp),
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}
