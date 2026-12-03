package io.xflow.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.ResizeMode
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback

/** 根布局提供的共享元素作用域；不在根 AnimatedContent 里时为空，组件自动退化成普通布局。 */
internal val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 根 AnimatedContent 的内容作用域，共享元素必须知道自己是哪次转场进来的。 */
internal val LocalNavAnimatedVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Stable identity for a bookmark visual shared between its source row and detail page. */
internal data class BookmarkSharedElementKey(
    val itemId: String,
    val element: Element,
) {
    enum class Element { Favicon, Title, Cover }
}

/**
 * 长按进入多选时的触觉确认。
 *
 * 动效只能解决「看见」：长按没有即时视觉反馈，不给震动的话手指会以为没按上。
 */
@Composable
internal fun rememberLongPressHaptic(): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) {
        { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
}

/**
 * 把「列表里的图标 / 标题」和「详情页里的同一处」接成一次共享元素转场。
 *
 * 作用域从组合局部变量取，所以列表行、网格卡片、详情页都不需要额外传参；
 * 在 preview、通知里的小组合等没有根作用域的地方，返回原 Modifier，不影响渲染。
 * 系统关掉动画时直接不接共享元素（整页交叉淡入仍然可用）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.bookmarkSharedElement(
    itemId: String,
    element: BookmarkSharedElementKey.Element,
): Modifier {
    if (LocalMotionScale.current == 0f) return this
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val visibilityScope = LocalNavAnimatedVisibilityScope.current ?: return this
    val motion = XFlowMotion.specs

    return with(sharedScope) {
        val state = rememberSharedContentState(
            key = BookmarkSharedElementKey(itemId = itemId, element = element),
        )
        when (element) {
            BookmarkSharedElementKey.Element.Favicon -> this@bookmarkSharedElement.sharedElement(
                sharedContentState = state,
                animatedVisibilityScope = visibilityScope,
            )

            // 标题两端字号不同：按宽度等比缩放到目标 bounds，读起来像「同一个标题长大」，
            // 而不是两个标题淡入淡出。
            BookmarkSharedElementKey.Element.Title,
            // 网格卡片封面 → 详情页大封面：两端都是 16:9 图块，同标题一样按宽度
            // 等比缩放；无封面的条目两端都在画同一套占位（渐变 + favicon），观感一致。
            BookmarkSharedElementKey.Element.Cover -> this@bookmarkSharedElement.sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = visibilityScope,
                enter = fadeIn(motion.fade()),
                exit = fadeOut(motion.fadeFast()),
                resizeMode = ResizeMode.scaleToBounds(contentScale = ContentScale.FillWidth),
            )
        }
    }
}
