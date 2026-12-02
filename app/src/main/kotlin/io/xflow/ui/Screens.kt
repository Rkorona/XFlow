package io.xflow.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    data object Settings : Screen
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun XFlowRoot(vm: AppViewModel) {
    var screen by remember { mutableStateOf<Screen>(Screen.BookmarkList) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    /** 列表下滑时整条导航栏滑走、上滑时回来；状态交给 M3E 的 scrollBehavior。 */
    val navScrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = FloatingToolbarExitDirection.Bottom,
    )
    /** 从详情页返回时回哪个页面（从首页或某个收藏夹页进来都可能）。 */
    var detailReturn by remember { mutableStateOf<Screen>(Screen.BookmarkList) }

    val snackbarHostState = remember { SnackbarHostState() }
    val status by vm.status.collectAsStateWithLifecycle()

    // 切页面时把导航栏放回展开位置，否则新页面上来就是滑走的状态
    LaunchedEffect(screen) { navScrollBehavior.state.offset = 0f }

    // 从分享目标 / 其它 Activity 回到这里时重新读库，
    // 否则刚收藏的条目不会出现在列表里。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    LaunchedEffect(status) {
        val message = status ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        vm.clearStatus()
    }

    // 当前页签；详情页为 null（这些页面上不显示导航栏）
    val destination = Destination.of(screen)
    // transitionSpec 不是 @Composable 上下文，motionScheme 必须在这里先取出来
    val motionScheme = MaterialTheme.motionScheme

    Box(modifier = Modifier.fillMaxSize().nestedScroll(navScrollBehavior)) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                fadeIn(motionScheme.fastEffectsSpec()) togetherWith
                    fadeOut(motionScheme.fastEffectsSpec())
            },
            label = "root_screen_transition",
        ) { current ->
            when (current) {
                Screen.BookmarkList -> BookmarkListScreen(
                    vm = vm,
                    selection = selection,
                    onSelectionChange = { selection = it },
                    onOpenItem = { id ->
                        detailReturn = Screen.BookmarkList
                        screen = Screen.Detail(id)
                    },
                    // 头像就是「我的账号」入口：同步配置、手动同步都在设置页
                    onOpenSettings = {
                        selection = emptySet()
                        screen = Screen.Settings
                    },
                )

                Screen.Collections -> CollectionsScreen(
                    vm = vm,
                    onOpenFolder = { id ->
                        selection = emptySet()
                        screen = Screen.FolderPage(id)
                    },
                )

                is Screen.FolderPage -> CollectionScreen(
                    vm = vm,
                    folderId = current.id,
                    onBack = {
                        // 父级可能已被另一台设备删除，找不到就回收藏夹根页
                        screen = vm.parentOf(current.id)?.let { Screen.FolderPage(it) }
                            ?: Screen.Collections
                    },
                    onOpenFolder = { id ->
                        selection = emptySet()
                        screen = Screen.FolderPage(id)
                    },
                    onOpenItem = { id ->
                        detailReturn = current
                        screen = Screen.Detail(id)
                    },
                )

                is Screen.Detail -> ItemDetailScreen(
                    vm = vm,
                    id = current.id,
                    onBack = { screen = detailReturn },
                )

                Screen.Settings -> SettingsScreen(
                    vm = vm,
                    onBack = { screen = Screen.BookmarkList },
                )
            }
        }

        // Snackbar 位于悬浮导航栏上方，避免遮挡
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = if (destination != null) {
                        FloatingNavBarDefaults.ContentBottomInset
                    } else {
                        16.dp
                    },
                    start = 16.dp,
                    end = 16.dp,
                ),
        )

        // 悬浮导航栏（仅顶层页面显示；多选时让位给上下文工具栏）
        AnimatedVisibility(
            visible = destination != null && selection.isEmpty(),
            enter = slideInVertically(motionScheme.defaultSpatialSpec()) { it } +
                fadeIn(motionScheme.defaultEffectsSpec()),
            exit = slideOutVertically(motionScheme.defaultSpatialSpec()) { it } +
                fadeOut(motionScheme.defaultEffectsSpec()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            FloatingNavBar(
                current = destination,
                onSelect = { target ->
                    if (destination != target) {
                        selection = emptySet()
                        screen = target.rootScreen()
                    }
                },
                scrollBehavior = navScrollBehavior,
            )
        }
    }
}
