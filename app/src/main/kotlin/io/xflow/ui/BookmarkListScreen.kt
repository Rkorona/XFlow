package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.xflow.data.Item
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** XFlow 主首页：搜索与快速访问优先，最近收录作为视觉入口，书签列表保持紧凑。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookmarkListScreen(
    vm: AppViewModel,
    selection: SelectionState,
    onOpenItem: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCollections: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val allItems by vm.items.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val owner by vm.githubOwner.collectAsStateWithLifecycle()
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()
    val pending by vm.pendingChanges.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val recentSearches by vm.recentSearches.collectAsStateWithLifecycle()
    val totalCount by vm.totalCount.collectAsStateWithLifecycle()
    val unfiledCount by vm.unfiledCount.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var collectionDialog by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var removeTagDialog by remember { mutableStateOf(false) }
    var removeCollectionDialog by remember { mutableStateOf(false) }
    // 排序/布局/分页数是用户的选择，住在 ViewModel 里（AnimatedContent 会销毁离场
    // 页面，rememberSaveable 在这个导航方式下不会恢复），进详情再回来不丢。
    val sortMode by vm.homeSortMode.collectAsStateWithLifecycle()
    val layoutMode by vm.homeLayoutMode.collectAsStateWithLifecycle()
    val visibleCount by vm.homeVisibleCount.collectAsStateWithLifecycle()

    val hasSelection by remember(selection) { derivedStateOf { selection.value.isNotEmpty() } }
    val selectionCount by remember(selection) { derivedStateOf { selection.value.size } }
    val parsedQuery = remember(filter.query) { SearchQuery.parse(filter.query) }
    val effectiveCollection = filter.collection ?: parsedQuery.folder
    val effectiveTag = filter.tag ?: parsedQuery.tag
    val filtering = !parsedQuery.isEmpty || filter.collection != null || filter.tag != null
    val configured = vm.settings.isConfigured
    val syncLabel = when {
        !configured -> "本地"
        syncing -> "同步中"
        pending > 0 -> "待推 $pending"
        lastSync == null -> "已连接"
        lastSync?.ok == false -> "同步失败"
        else -> relativeTime(lastSync?.at).ifBlank { "已同步" }
    }
    val syncFailed = configured && lastSync?.ok == false
    val onSyncClick: () -> Unit = remember(configured, onOpenSettings) {
        { if (configured) vm.syncNow() else onOpenSettings() }
    }

    // Store.queryForUi 默认按收藏时间倒序；只有用户明确切换排序时才创建副本。
    val displayedItems = remember(allItems, sortMode) {
        when (sortMode) {
            HomeSortMode.NEWEST -> allItems
            HomeSortMode.OLDEST -> allItems.asReversed()
            HomeSortMode.UPDATED -> allItems.sortedByDescending { it.updatedAt }
            HomeSortMode.TITLE -> allItems.sortedBy { (it.title ?: it.url).lowercase() }
        }
    }
    val recentItems = remember(allItems) { allItems.take(8) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val itemRows = remember(displayedItems, today, zone) {
        displayedItems.map { item -> item to timeLabelOf(item, zone, today) }
    }
    // 首页只渲染一页。几百条时把全部塞进 LazyColumn，虽然组合是懒的，但
    // remember(itemRows) 的映射、grid 分组、animateItem 的 key 表都是全量的。
    // 换筛选 / 换排序 = 换结果集，回第一页的重置在 ViewModel 的 setter 里做。
    val visibleRows = remember(itemRows, visibleCount) { itemRows.take(visibleCount) }
    val visibleGridRows = remember(visibleRows) { visibleRows.chunked(2) }
    val remaining = (itemRows.size - visibleRows.size).coerceAtLeast(0)

    // 列表↔网格切换：Compose 的懒加载容器只能补间「位置」，补不了条目「尺寸」——
    // 直接换布局的结果就是卡片瞬间变大/变小。所以这里先淡出列表主体、换布局、再淡入，
    // 把尺寸跳变藏在全透明的那一帧里。位置变化仍然由 animateItem 的 placementSpec 负责。
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()

    val bodyAlpha = remember { Animatable(1f) }
    val bodyAlphaState = bodyAlpha.asState()
    val layoutScope = rememberCoroutineScope()
    // 连点两个段时取消上一次切换，否则会停在半透明状态或者「点了没反应」。
    val switchJob = remember { mutableStateOf<Job?>(null) }
    // 动画期间的临时登记；静态下与 layoutMode 相等，不需要跨页面存活。
    var requestedLayoutMode by remember { mutableStateOf(HomeLayoutMode.LIST) }
    fun switchLayoutMode(mode: HomeLayoutMode) {
        if (mode == requestedLayoutMode) return
        requestedLayoutMode = mode
        switchJob.value?.cancel()
        switchJob.value = layoutScope.launch {
            bodyAlpha.animateTo(0f, motion.fadeFast())
            vm.setHomeLayoutMode(mode)
            bodyAlpha.animateTo(1f, motion.fade())
        }
    }

    // 回调稳定化：列表滚动时，行不因为父级重组而全部失效。
    val latestOnOpen = rememberUpdatedState(onOpenItem)
    val latestQuery = rememberUpdatedState(filter.query)
    // 多选态下点一下就是「勾上/取消」，给一次轻微触觉反馈，否则只有 1px 的勾图标变化
    val haptics = LocalHapticFeedback.current
    val onSelect: (Item) -> Unit = remember(selection, haptics) {
        { item ->
            if (selection.value.isEmpty()) {
                vm.rememberSearch(latestQuery.value)
                latestOnOpen.value(item.id)
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                selection.toggle(item.id)
            }
        }
    }
    val onLongSelect: (Item) -> Unit = remember(selection) { { item -> selection.add(item.id) } }
    fun selectedItems() = displayedItems.filter { selection.contains(it.id) }
    val allSelected = displayedItems.isNotEmpty() && selectionCount == displayedItems.size

    if (hasSelection) BackHandler { selection.clear() }
    LaunchedEffect(filter.query, filter.collection, filter.tag) { selection.clear() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = onSyncClick,
            modifier = Modifier.fillMaxSize(),
        ) {
        LazyColumn(
            // 滚动位置住在 ViewModel 里：页面被 AnimatedContent 销毁重建时不能丢，
            // 否则从详情页返回会回到列表顶部。
            state = vm.homeListState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 136.dp),
        ) {
            item(key = "brand_header") {
                DashboardBrandHeader(
                    syncing = syncing,
                    configured = configured,
                    syncLabel = syncLabel,
                    syncFailed = syncFailed,
                    onSyncClick = onSyncClick,
                ) {
                    GitHubProfileButton(owner = owner, onClick = onOpenSettings)
                }
            }

            item(key = "intro") {
                DashboardIntro(total = totalCount)
            }

            if (!configured) {
                item(key = "setup_banner") {
                    DashboardSetupBanner(onConfigure = onOpenSettings)
                }
            }

            item(key = "search") {
                DashboardSearchRow(
                    query = filter.query,
                    onQueryChange = vm::setQuery,
                    onAdd = { showAddDialog = true },
                )
            }

            item(key = "state_filters") {
                DashboardStateFilters(
                    favorite = parsedQuery.favorite,
                    unread = parsedQuery.readState == false,
                    broken = parsedQuery.broken,
                    onToggleFavorite = {
                        vm.setQuery(toggleQueryToken(filter.query, "is:favorite"))
                    },
                    onToggleUnread = {
                        vm.setQuery(toggleQueryToken(filter.query, "is:unread"))
                    },
                    onToggleBroken = {
                        vm.setQuery(toggleQueryToken(filter.query, "is:broken"))
                    },
                )
            }

            if (filter.query.isBlank() && filter.collection == null && filter.tag == null &&
                recentSearches.isNotEmpty()
            ) {
                item(key = "recent_searches") {
                    DashboardRecentSearches(
                        searches = recentSearches,
                        onPick = { vm.setQuery(it) },
                        onClear = vm::clearRecentSearches,
                    )
                }
            }

            item(key = "stats") {
                DashboardStats(
                    bookmarkCount = totalCount,
                    folderCount = collections.size,
                    syncLabel = syncLabel,
                    onAll = {
                        vm.setQuery("")
                        vm.setCollection(null)
                        vm.setTag(null)
                    },
                    onCollections = onOpenCollections,
                    onSync = onSyncClick,
                )
            }

            item(key = "tools") {
                DashboardToolsRow(
                    tagCount = tags.size,
                    trashCount = deletedCount,
                    onTags = onOpenTags,
                    onTrash = onOpenTrash,
                )
            }

            item(key = "quick_access_heading") {
                DashboardSectionHeading(
                    title = "快速访问",
                    actionLabel = "管理收藏夹 ↗",
                    onAction = onOpenCollections,
                )
            }
            item(key = "quick_access_folders") {
                DashboardFolderStrip(
                    total = totalCount,
                    unfiledCount = unfiledCount,
                    // 有任何筛选（文本/操作符/收藏夹/标签）时，「全部」就不是当前视图
                    allSelected = !filtering,
                    unfiledSelected = parsedQuery.unfiled,
                    collections = collections,
                    filter = filter.copy(collection = effectiveCollection, tag = effectiveTag),
                    onAll = {
                        vm.setQuery("")
                        vm.setCollection(null)
                        vm.setTag(null)
                    },
                    onUnfiled = {
                        // 再点一次同 chip = 取消，和收藏夹 chip 的行为一致
                        if (parsedQuery.unfiled) vm.setQuery("") else vm.openUnfiled()
                    },
                    onCollection = vm::setCollection,
                )
            }

            if (!filtering && recentItems.isNotEmpty()) {
                item(key = "recent_heading") {
                    DashboardSectionHeading(title = "最近收录", note = "向左滑动浏览")
                }
                item(key = "recent_carousel") {
                    DashboardRecentCarousel(
                        items = recentItems,
                        onOpen = onSelect,
                    )
                }
            }

            // filter is collected from StateFlow; cache delegated properties before null checks
            // so Kotlin can safely smart-cast the stable local values.
            val listTitle = when {
                parsedQuery.unfiled -> "未分类"
                parsedQuery.text.isNotBlank() -> "搜索结果"
                parsedQuery.favorite -> "收藏"
                parsedQuery.readState == false -> "未读"
                parsedQuery.readState == true -> "已读"
                parsedQuery.highlighted -> "有高亮"
                parsedQuery.broken -> "失效链接"
                parsedQuery.untagged -> "未打标签"
                effectiveCollection != null && effectiveTag != null ->
                    "${effectiveCollection.substringAfterLast('/')} · #$effectiveTag"
                effectiveCollection != null -> effectiveCollection.substringAfterLast('/')
                effectiveTag != null -> "#$effectiveTag"
                else -> "全部书签"
            }
            item(key = "list_heading") {
                DashboardListHeading(
                    title = listTitle,
                    count = displayedItems.size,
                    sortMode = sortMode,
                    onSortModeChange = vm::setHomeSortMode,
                    layoutMode = layoutMode,
                    onLayoutModeChange = ::switchLayoutMode,
                )
            }

            if (itemRows.isEmpty()) {
                item(key = "empty_state") {
                    // 搜到 0 条 / 清空搜索时，空态和其它行一样淡入淡出，不再硬切。
                    EmptyState(
                        // 只有操作符（如 is:unfiled）时不要把原始查询串漏进文案；
                        // 纯文本搜索才显示「没有匹配「xxx」」
                        query = if (parsedQuery.text.isNotBlank()) filter.query else "",
                        hasFilter = effectiveCollection != null || effectiveTag != null ||
                            parsedQuery.site != null || parsedQuery.untagged || parsedQuery.unfiled ||
                            parsedQuery.favorite || parsedQuery.readState != null ||
                            parsedQuery.highlighted || parsedQuery.broken,
                        modifier = Modifier.animateItem(
                            fadeInSpec = itemEnter,
                            placementSpec = itemPlacement,
                            fadeOutSpec = itemExit,
                        ),
                    )
                }
            } else if (layoutMode == HomeLayoutMode.LIST) {
                items(
                    items = visibleRows,
                    key = { it.first.id },
                    contentType = { "bookmark" },
                ) { (item, timeLabel) ->
                    DashboardBookmarkRow(
                        item = item,
                        timeLabel = timeLabel,
                        selection = selection,
                        onClick = onSelect,
                        onLongClick = onLongSelect,
                        highlight = parsedQuery.text.takeIf { it.isNotBlank() },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            )
                            .layoutSwitchLayer(bodyAlphaState)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            } else {
                items(
                    items = visibleGridRows,
                    key = { row -> "grid_${row.first().first.id}" },
                    contentType = { "bookmark_grid_row" },
                ) { row ->
                    Row(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            )
                            .layoutSwitchLayer(bodyAlphaState)
                            .fillMaxWidth()
                            // 同一行两张卡片等高：摘要长短不一时不会一高一矮
                            .height(IntrinsicSize.Max)
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { (item, timeLabel) ->
                            DashboardBookmarkGridCard(
                                item = item,
                                timeLabel = timeLabel,
                                selection = selection,
                                onClick = onSelect,
                                onLongClick = onLongSelect,
                                highlight = parsedQuery.text.takeIf { it.isNotBlank() },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            if (remaining > 0) {
                item(key = "load_more") {
                    LoadMoreRow(
                        remaining = remaining,
                        onLoadMore = vm::homeLoadMore,
                    )
                }
            }
        }
        }

        // 多选时显示批量工具栏；底部导航在根布局中自动让位。
        AnimatedVisibility(
            visible = hasSelection,
            // 从底部滑上来：和导航栏让位同向，读起来像「同一条工具栏换了内容」。
            enter = slideInVertically(motion.spatial()) { it } + fadeIn(motion.fade()),
            exit = slideOutVertically(motion.spatialFast()) { it } + fadeOut(motion.fadeFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            SelectionFloatingToolbar(
                count = selectionCount,
                allSelected = allSelected,
                onSelectAll = { selection.setAll(displayedItems.map { it.id }) },
                onTag = { tagDialog = true },
                onCollection = { collectionDialog = true },
                onMove = { moveDialog = true },
                onRemoveTag = { removeTagDialog = true },
                onRemoveCollection = { removeCollectionDialog = true },
                onDelete = {
                    vm.deleteWithUndo(selectedItems())
                    selection.clear()
                },
                onClear = { selection.clear() },
            )
        }
    }

    if (showAddDialog) {
        AddBookmarkSheet(
            onDismiss = { showAddDialog = false },
            onSave = { url, title, tags, collection ->
                showAddDialog = false
                vm.addUrl(url, title, collection = collection, tags = tags)
            },
        )
    }

    if (tagDialog) {
        TagPickerSheet(
            allTags = tags.map { it.first },
            onDismiss = { tagDialog = false },
            onConfirm = { picked ->
                tagDialog = false
                val targets = selectedItems()
                vm.addTagsTo(targets, picked)
                selection.clear()
            },
        )
    }

    if (collectionDialog) {
        FolderPickerSheet(
            folders = folders,
            onDismiss = { collectionDialog = false },
            onConfirm = { path ->
                collectionDialog = false
                vm.setCollectionFor(selectedItems(), path)
                selection.clear()
            },
        )
    }

    if (moveDialog) {
        val targets = selectedItems()
        FolderPickerSheet(
            folders = folders,
            title = "移动到收藏夹",
            supportingText = "选中的 ${targets.size} 条书签会从原收藏夹移到目标位置。",
            confirmLabel = "移动",
            allowRoot = true,
            onDismiss = { moveDialog = false },
            onConfirm = { path ->
                moveDialog = false
                vm.moveToCollection(targets, path.ifBlank { null })
                selection.clear()
            },
        )
    }

    if (removeTagDialog) {
        val targets = selectedItems()
        TagPickerSheet(
            allTags = targets.flatMap { it.tags }.distinct().sorted(),
            title = "移除标签",
            supportingText = "从选中的 ${targets.size} 条书签移除标签。",
            confirmVerb = "移除",
            allowCreate = false,
            onDismiss = { removeTagDialog = false },
            onConfirm = { picked ->
                removeTagDialog = false
                vm.removeTagsFrom(targets, picked)
                selection.clear()
            },
        )
    }

    if (removeCollectionDialog) {
        val targets = selectedItems()
        val present = targets.flatMap { it.collections }.toSet()
        FolderPickerSheet(
            folders = folders.filter { it.path in present },
            title = "移出收藏夹",
            supportingText = "从选中的 ${targets.size} 条书签移出所选收藏夹。",
            confirmLabel = "移出",
            onDismiss = { removeCollectionDialog = false },
            onConfirm = { path ->
                removeCollectionDialog = false
                vm.removeCollectionFrom(targets, path)
                selection.clear()
            },
        )
    }
}

/** 右上角 GitHub 入口；未配置时显示占位人像，点击进入设置。 */
@Composable
private fun GitHubProfileButton(
    owner: String?,
    onClick: () -> Unit,
) {
    if (owner.isNullOrBlank()) {
        FilledTonalIconButton(onClick = onClick) {
            Icon(Icons.Outlined.Person, contentDescription = "账号与同步设置")
        }
        return
    }

    IconButton(onClick = onClick) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Person,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            AsyncImage(
                model = "https://github.com/$owner.png?size=160",
                contentDescription = "GitHub 账号",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * 列表 / 网格切换时的「溶解 + 微缩放」。
 *
 * alpha 从 State 里读，动画过程中只重绘、不重组；顺带用 6% 的缩放给一点尺寸线索，
 * 让切换看起来是「卡片收起来、再展开」，而不是单纯的闪一下。
 */
private fun Modifier.layoutSwitchLayer(alpha: State<Float>): Modifier = graphicsLayer {
    val value = alpha.value
    this.alpha = value
    val scale = 0.94f + 0.06f * value
    scaleX = scale
    scaleY = scale
}

/**
 * 列表底部：显式"加载更多"。
 *
 * 故意不做"滑到底自动加载"——那会让这一行永远只是一帧（组合即触发，
 * 用户看不到「还有 N 条」），而且几百条时等于没有上限。保持一次点击一页，
 * 用户随时知道自己看到哪儿了。
 */
@Composable
private fun LoadMoreRow(remaining: Int, onLoadMore: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(onClick = onLoadMore) {
            Text("加载更多 · 还有 $remaining 条")
        }
    }
}
