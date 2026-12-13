package io.xflow.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.ui.navigation.Destination
import io.xflow.ui.navigation.FloatingNavBar
import io.xflow.ui.navigation.FloatingNavBarDefaults

sealed interface Screen {

    data object BookmarkList : Screen
    data object Collections : Screen
    data class FolderPage(val id: String) : Screen
    data class Detail(val id: String) : Screen
    data object Trash : Screen
    data object Tags : Screen
    data object Duplicates : Screen
    data object BrokenLinks : Screen
    data object Settings : Screen
    data object SettingsAppearance : Screen
    data object SettingsSync : Screen
    data object SettingsData : Screen
}

/** 描述页面层级变化的方向；顶层页签互切不使用层级滑动。 */
private enum class ScreenMotion { TopLevel, Forward, Backward }

/**
 * 把当前页面编码成稳定字符串存进 saved state。
 *
 * 转屏会重建 Activity（没声明 `configChanges`，故意的：加它会让 Compose 资源不重建），
 * 不存的话在详情页或子收藏夹里转一下屏幕就掉回首页。未知值回落到首页，不抛异常。
 *
 * `save` 用穷举 `when(Screen)` 而不是查表：新增页签时编译器会提醒这里补分支。
 */
private val ScreenSaver: Saver<Screen, String> = Saver(
    save = { screen ->
        when (screen) {
            Screen.BookmarkList -> "list"
            Screen.Collections -> "collections"
            Screen.Settings -> "settings"
            Screen.SettingsAppearance -> "settings_appearance"
            Screen.SettingsSync -> "settings_sync"
            Screen.SettingsData -> "settings_data"
            Screen.Trash -> "trash"
            Screen.Tags -> "tags"
            Screen.Duplicates -> "duplicates"
            Screen.BrokenLinks -> "broken"
            is Screen.FolderPage -> "folder:${screen.id}"
            is Screen.Detail -> "detail:${screen.id}"
        }
    },
    restore = { value ->
        when (value) {
            "list" -> Screen.BookmarkList
            "collections" -> Screen.Collections
            "settings" -> Screen.Settings
            "settings_appearance" -> Screen.SettingsAppearance
            "settings_sync" -> Screen.SettingsSync
            "settings_data" -> Screen.SettingsData
            "trash" -> Screen.Trash
            "tags" -> Screen.Tags
            "duplicates" -> Screen.Duplicates
            "broken" -> Screen.BrokenLinks
            else -> when {
                value.startsWith("folder:") -> Screen.FolderPage(value.removePrefix("folder:"))
                value.startsWith("detail:") -> Screen.Detail(value.removePrefix("detail:"))
                else -> Screen.BookmarkList
            }
        }
    },
)

private fun Screen.isTopLevelDestination(): Boolean = when (this) {
    Screen.BookmarkList, Screen.Collections, Screen.Settings -> true
    is Screen.FolderPage, is Screen.Detail, Screen.Trash, Screen.Tags,
    Screen.Duplicates, Screen.BrokenLinks,
    Screen.SettingsAppearance, Screen.SettingsSync, Screen.SettingsData -> false
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun XFlowRoot(vm: AppViewModel) {
    var screen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.BookmarkList)
    }
    var screenMotion by remember { mutableStateOf(ScreenMotion.TopLevel) }
    fun navigateTo(target: Screen, motion: ScreenMotion) {
        if (target != screen) {
            screenMotion = motion
            screen = target
        }
    }
    /** 多选状态装在一个稳定对象里，避免它一变就重建整棵子树（见 SelectionState）。 */
    val selection = remember { SelectionState() }
    /** 根布局只关心「有没有选中」，用派生状态把它和选中项的增删解耦。 */
    val hasSelection by remember(selection) { derivedStateOf { selection.value.isNotEmpty() } }
    /** 收藏夹 / 目录页进入批量管理模式时，同样让底部导航栏让位给批量操作坞。 */
    var folderSelectionActive by remember { mutableStateOf(false) }
    /** 列表下滑时整条导航栏滑走、上滑时回来；状态交给 M3E 的 scrollBehavior。 */
    val navScrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = FloatingToolbarExitDirection.Bottom,
    )
    /** 从详情页返回时回哪个页面（从首页或某个收藏夹页进来都可能）。同样要能过转屏。 */
    var detailReturn by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.BookmarkList)
    }
    /** 回收站可以从收藏夹页进，也可以从首页第二张卡片进，返回要回到来的地方。 */
    var trashReturn by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.Collections)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val status by vm.status.collectAsStateWithLifecycle()
    /** 转场 spec 是非 @Composable 的 lambda 里用的，先在这里取出来。 */
    val motion = XFlowMotion.specs

    // 切页面时把导航栏放回展开位置，否则新页面上来就是滑走的状态
    LaunchedEffect(screen) {
        navScrollBehavior.state.offset = 0f
        folderSelectionActive = false
    }

    // 从分享目标 / 其它 Activity 回到这里时重新读库，
    // 否则刚收藏的条目不会出现在列表里。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    LaunchedEffect(status) {
        val message = status ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message.text,
            actionLabel = message.actionLabel,
            withDismissAction = message.actionLabel != null,
            // 可撤销的提示给足时间（Material 的 Long ≈ 10s），别让手指还没伸到就消失
            duration = if (message.actionLabel != null) {
                SnackbarDuration.Long
            } else {
                SnackbarDuration.Short
            },
        )
        vm.clearStatus()
        if (result == SnackbarResult.ActionPerformed) message.onAction?.invoke()
    }

    // 当前页签；详情页为 null（这些页面上不显示导航栏）
    val destination = Destination.of(screen)
    // 根布局自己铺底色：转场时两个页面都在缩放，缝隙里漏出来的不能是窗口白底。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .nestedScroll(navScrollBehavior),
    ) {
        // 共享元素要跨页面绘制，作用域必须挂在 AnimatedContent 外面。
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            val sharedScope = this
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val topLevelSwitch = initialState.isTopLevelDestination() &&
                        targetState.isTopLevelDestination()
                    when {
                        topLevelSwitch || screenMotion == ScreenMotion.TopLevel -> {
                            // 首页 / 收藏夹 / 设置：轻微缩放交叉淡入，不制造层级位移。
                            (fadeIn(motion.fade()) +
                                scaleIn(
                                    initialScale = 0.985f,
                                    animationSpec = motion.spatial(),
                                )) togetherWith
                                (fadeOut(motion.fadeFast()) +
                                    scaleOut(
                                        targetScale = 1.012f,
                                        animationSpec = motion.spatialFast(),
                                    ))
                        }

                        screenMotion == ScreenMotion.Backward -> {
                            // 返回：新页面从左侧恢复，当前页面向右退出。
                            (slideInHorizontally(
                                animationSpec = motion.spatial(),
                                initialOffsetX = { -it / 10 },
                            ) + fadeIn(motion.fade())) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = motion.spatialFast(),
                                    targetOffsetX = { it / 12 },
                                ) + fadeOut(motion.fadeFast()))
                        }

                        else -> {
                            // 深入：新页面从右侧进入，上一层轻轻向左退让。
                            (slideInHorizontally(
                                animationSpec = motion.spatial(),
                                initialOffsetX = { it / 10 },
                            ) + fadeIn(motion.fade())) togetherWith
                                (slideOutHorizontally(
                                    animationSpec = motion.spatialFast(),
                                    targetOffsetX = { -it / 12 },
                                ) + fadeOut(motion.fadeFast()))
                        }
                    }
                },
                label = "root_screen_transition",
            ) { current ->
                // 详情页/列表行从这里拿 scope，共享元素才知道自己属于哪次转场。
                CompositionLocalProvider(
                    LocalSharedTransitionScope provides sharedScope,
                    LocalNavAnimatedVisibilityScope provides this,
                ) {
                    when (current) {
                        Screen.BookmarkList -> BookmarkListScreen(
                            vm = vm,
                            selection = selection,
                            onOpenItem = { id ->
                                detailReturn = Screen.BookmarkList
                                navigateTo(Screen.Detail(id), ScreenMotion.Forward)
                            },
                            // 头像就是「我的账号」入口：同步配置、手动同步都在设置页
                            onOpenSettings = {
                                selection.clear()
                                navigateTo(Screen.Settings, ScreenMotion.TopLevel)
                            },
                            onOpenCollections = {
                                selection.clear()
                                navigateTo(Screen.Collections, ScreenMotion.TopLevel)
                            },
                            onOpenTags = { navigateTo(Screen.Tags, ScreenMotion.Forward) },
                            onOpenTrash = {
                                selection.clear()
                                trashReturn = Screen.BookmarkList
                                navigateTo(Screen.Trash, ScreenMotion.Forward)
                            },
                        )

                        Screen.Collections -> CollectionsScreen(
                            vm = vm,
                            onOpenFolder = { id ->
                                selection.clear()
                                navigateTo(Screen.FolderPage(id), ScreenMotion.Forward)
                            },
                            onOpenUnfiled = {
                                selection.clear()
                                vm.openUnfiled()
                                navigateTo(Screen.BookmarkList, ScreenMotion.TopLevel)
                            },
                            onOpenTrash = {
                                trashReturn = Screen.Collections
                                navigateTo(Screen.Trash, ScreenMotion.Forward)
                            },
                            onSelectionModeChange = { folderSelectionActive = it },
                        )

                        Screen.Trash -> TrashScreen(
                            vm = vm,
                            onBack = { navigateTo(trashReturn, ScreenMotion.Backward) },
                            onOpenItem = { id ->
                                detailReturn = Screen.Trash
                                navigateTo(Screen.Detail(id), ScreenMotion.Forward)
                            },
                        )

                        is Screen.FolderPage -> CollectionScreen(
                            vm = vm,
                            folderId = current.id,
                            onBack = {
                                // 父级可能已被另一台设备删除，找不到就回收藏夹根页
                                val parent = vm.parentOf(current.id)?.let { Screen.FolderPage(it) }
                                    ?: Screen.Collections
                                navigateTo(parent, ScreenMotion.Backward)
                            },
                            onOpenFolder = { id ->
                                selection.clear()
                                navigateTo(Screen.FolderPage(id), ScreenMotion.Forward)
                            },
                            onOpenItem = { id ->
                                detailReturn = current
                                navigateTo(Screen.Detail(id), ScreenMotion.Forward)
                            },
                            onSelectionModeChange = { folderSelectionActive = it },
                        )

                        Screen.Duplicates -> DuplicatesScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.SettingsData, ScreenMotion.Backward) },
                        )

                        Screen.BrokenLinks -> BrokenLinksScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.SettingsData, ScreenMotion.Backward) },
                            onOpenItem = { id ->
                                detailReturn = Screen.BrokenLinks
                                navigateTo(Screen.Detail(id), ScreenMotion.Forward)
                            },
                        )

                        Screen.Tags -> TagsScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.BookmarkList, ScreenMotion.Backward) },
                            onPick = { name ->
                                vm.setTag(name)
                                navigateTo(Screen.BookmarkList, ScreenMotion.Backward)
                            },
                        )

                        is Screen.Detail -> ItemDetailScreen(
                            vm = vm,
                            id = current.id,
                            onBack = { navigateTo(detailReturn, ScreenMotion.Backward) },
                        )

                        Screen.Settings -> SettingsScreen(
                            vm = vm,
                            onOpenAppearance = {
                                navigateTo(Screen.SettingsAppearance, ScreenMotion.Forward)
                            },
                            onOpenSyncConfig = {
                                navigateTo(Screen.SettingsSync, ScreenMotion.Forward)
                            },
                            onOpenDataMaintenance = {
                                navigateTo(Screen.SettingsData, ScreenMotion.Forward)
                            },
                        )

                        Screen.SettingsAppearance -> SettingsAppearanceScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.Settings, ScreenMotion.Backward) },
                        )

                        Screen.SettingsSync -> SettingsSyncScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.Settings, ScreenMotion.Backward) },
                        )

                        Screen.SettingsData -> SettingsDataScreen(
                            vm = vm,
                            onBack = { navigateTo(Screen.Settings, ScreenMotion.Backward) },
                            onOpenDuplicates = {
                                navigateTo(Screen.Duplicates, ScreenMotion.Forward)
                            },
                            onOpenBrokenLinks = {
                                navigateTo(Screen.BrokenLinks, ScreenMotion.Forward)
                            },
                        )
                    }
                }
            }
        }

        // Snackbar 位于悬浮导航栏上方，使用跟随明暗主题的 M3E 圆角样式（避免默认 inverseSurface 在深色下发白）
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = if (destination != null && !hasSelection && !folderSelectionActive) {
                        FloatingNavBarDefaults.ContentBottomInset
                    } else {
                        16.dp
                    },
                    start = 16.dp,
                    end = 16.dp,
                ),
        ) { data ->
            val colors = MaterialTheme.colorScheme
            Snackbar(
                snackbarData = data,
                shape = MaterialTheme.shapes.large,
                containerColor = colors.surfaceContainerHighest,
                contentColor = colors.onSurface,
                actionColor = colors.primary,
                actionContentColor = colors.primary,
                dismissActionContentColor = colors.onSurfaceVariant,
            )
        }

        // 悬浮导航栏（仅顶层页面显示；多选时让位给上下文工具栏）
        AnimatedVisibility(
            visible = destination != null && !hasSelection && !folderSelectionActive,
            enter = slideInVertically(motion.spatial()) { it } + fadeIn(motion.fade()),
            exit = slideOutVertically(motion.spatialFast()) { it } + fadeOut(motion.fadeFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            FloatingNavBar(
                current = destination,
                onSelect = { target ->
                    if (destination != target) {
                        selection.clear()
                        navigateTo(target.rootScreen(), ScreenMotion.TopLevel)
                    }
                },
                scrollBehavior = navScrollBehavior,
            )
        }
    }
}
