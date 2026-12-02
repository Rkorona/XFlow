package io.xflow.ui

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * XFlow Motion 2.0：全应用唯一的动效来源。
 *
 * 规则（违反就会重新出现「同一次手势里两种物理」的问题）：
 * 1. 位移 / 尺寸 / 缩放 / 圆角这类**空间**变化，一律用 [XFlowMotionSpecs.spatialFast]
 *    或 [XFlowMotionSpecs.spatial]（M3E 弹簧），不要再写 `tween(300)`。
 * 2. 透明度 / 颜色这类**效果**变化，用 [XFlowMotionSpecs.fade] / [XFlowMotionSpecs.fadeFast]。
 * 3. 组件里不许自己写毫秒数。真需要新档位，加在 [XFlowMotionSpecs] 上。
 *
 * 弹簧方案必须是单例：`MotionScheme.expressive()` 每次调用都返回新实例，
 * 放进组合里会导致下游 `remember(spec)` 全部失效、正在跑的动画被打断。
 * 所以这里创建一次，[io.xflow.ui.theme.XFlowTheme] 通过 [LocalXFlowMotion] 下发同一个对象。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal val XFlowMotionScheme: MotionScheme = MotionScheme.expressive()

internal object XFlowMotion {
    /** 只用于需要显式毫秒的场景（例如无限循环动画的对齐），常规动效请用 [specs]。 */
    const val QuickDuration = 140
    const val StandardDuration = 210
    const val NavigationDuration = 300
    const val EmphasizedDuration = 380

    /** 当前主题下的动效档位；默认值与主题提供的是同一个实例，preview 里也能直接用。 */
    val specs: XFlowMotionSpecs
        @Composable
        @ReadOnlyComposable
        get() = LocalXFlowMotion.current
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Immutable
internal class XFlowMotionSpecs(internal val scheme: MotionScheme = XFlowMotionScheme) {

    /** 快速空间档（≈250ms，收尾带一点回弹）：按压、图标缩放、小范围位移。 */
    fun <T> spatialFast(): FiniteAnimationSpec<T> = scheme.fastSpatialSpec()

    /** 常规空间档（≈380ms）：页面切换、尺寸变化、展开收起。 */
    fun <T> spatial(): FiniteAnimationSpec<T> = scheme.defaultSpatialSpec()

    /** 快速效果档（≈130ms）：退出淡出、颜色切换。 */
    fun <T> fadeFast(): FiniteAnimationSpec<T> = scheme.fastEffectsSpec()

    /** 常规效果档（≈200ms）：进入淡入、交叉淡入。 */
    fun <T> fade(): FiniteAnimationSpec<T> = scheme.defaultEffectsSpec()

    /**
     * 给 `Modifier.animateItem()` 用的组合：显式传 spec，才不会被 LazyList 的默认弹簧
     * 打乱列表里其它动效的节奏。
     */
    fun itemEnter(): FiniteAnimationSpec<Float> = scheme.defaultEffectsSpec()

    fun itemExit(): FiniteAnimationSpec<Float> = scheme.fastEffectsSpec()

    fun itemPlacement(): FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> =
        scheme.defaultSpatialSpec()
}

/** 主题下发；默认实例与主题提供的是同一个 [XFlowMotionSpecs]，所以 `remember(specs)` 安全。 */
internal val LocalXFlowMotion = staticCompositionLocalOf { XFlowMotionSpecs() }

/**
 * 系统「动画时长缩放」为 0 时（开发者选项 / 无障碍「移除动画」），跳过共享元素这类
 * 强位移转场。普通的淡入淡出 / 弹簧由 Compose 自己按缩放比例缩短，不用额外处理。
 */
internal val LocalMotionScale = staticCompositionLocalOf { 1f }

/** 读一次系统动画缩放；它变化需要重建 Activity，所以不需要监听。 */
@Composable
internal fun rememberSystemMotionScale(): Float {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
}
